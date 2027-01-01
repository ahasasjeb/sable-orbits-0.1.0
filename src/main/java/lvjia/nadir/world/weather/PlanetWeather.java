package lvjia.nadir.world.weather;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.EarthTerrain;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.RandomSupport;
import org.joml.Vector3d;

/** The vanilla Overworld owns the weather clock. Only atmospheres that support a
 * phenomenon translate that clock into local weather. No per-planet timers or save migration. */
public final class PlanetWeather {
    public enum Precipitation { NONE, RAIN, SNOW, METHANE }
    public record Sample(Precipitation precipitation, float intensity, float thunder, boolean permanentClouds) {}
    public record Column(Sample weather, Direction up, double floorRadius, double ceilingRadius) {
        public Sample atRadius(double radius) {
            return radius >= floorRadius && radius <= ceilingRadius ? weather : quiet(weather.permanentClouds());
        }
    }

    private static final Sample QUIET = new Sample(Precipitation.NONE, 0, 0, false);
    private static final Sample OVERCAST = new Sample(Precipitation.NONE, 0, 0, true);
    private static final Column EMPTY = new Column(QUIET, Direction.UP, 0, 0);
    public static final double FLASH_RADIUS = .24;
    private static final int FLASH_WINDOW = 117; // ticks; visual cadence, not a meteorological rate

    private PlanetWeather() {}

    private static Sample quiet(boolean permanentClouds) { return permanentClouds ? OVERCAST : QUIET; }

    public static Sample climate(Celestial body, Biome.Precipitation biome, float rain, float thunder) {
        rain = Math.clamp(rain, 0, 1);
        // Level#getThunderLevel already includes the rain envelope: don't multiply it twice.
        thunder = Math.clamp(thunder, 0, rain);
        if (body == Celestial.VENUS) return OVERCAST;
        if (Atmosphere.giant(body)) return thunder == 0 ? OVERCAST : new Sample(Precipitation.NONE, 0, thunder, true);
        if (rain == 0) return QUIET;
        if (body == Celestial.TITAN) return new Sample(Precipitation.METHANE, rain, 0, false);
        if (body != Celestial.EARTH || biome == Biome.Precipitation.NONE) return QUIET;
        return new Sample(biome == Biome.Precipitation.SNOW ? Precipitation.SNOW : Precipitation.RAIN, rain, thunder, false);
    }

    public static Sample at(Level level, PlanetAtlas surface, float partialTick) {
        return surface == null ? QUIET : atLocal(level, surface, surface.local(), partialTick);
    }

    /** local is a position relative to the *centre* of the core block in the rotating plot. */
    public static Sample atLocal(Level level, PlanetAtlas surface, Vector3d local, float partialTick) {
        if (surface == null || !PlanetaryWorld.isSurface(level)) return QUIET;
        var type = surface.planet().type();
        double altitude = Math.abs(local.get(local.maxComponent())) - surface.planet().side() * .5;
        if (altitude > ceiling(type) || Atmosphere.giant(type) && altitude < giantFloor(surface)) {
            return quiet(type == Celestial.VENUS || Atmosphere.giant(type));
        }
        var column = column(level, surface, local, partialTick);
        return column.atRadius(Math.abs(local.get(local.maxComponent())));
    }

    static double ceiling(Celestial body) { return body == Celestial.EARTH ? EarthTerrain.RELIEF + 4 : 5; }

    // Limit electrical activity to the outer cloud region, not down to the metallic/icy core.
    private static double giantFloor(PlanetAtlas surface) {
        var type = surface.planet().type();
        // Largest negative cloud deck is the deep water cloud; its radius is in rotating plot units.
        return lvjia.nadir.world.CloudLayer.of(type).getFirst().blocks() - 1;
    }

    /** First exposed radius along a folded face; shared by contact, client precipitation and the shutter. */
    public static Column column(Level level, PlanetAtlas surface, Vector3d local, float partialTick) {
        if (surface == null || !PlanetaryWorld.isSurface(level)) return EMPTY;
        var type = surface.planet().type();
        var up = WeatherColumns.normal(local);
        double half = surface.planet().side() * .5;
        double top = half + ceiling(type);
        double bottom = WeatherColumns.ridge(local, up);
        boolean giant = Atmosphere.giant(type);
        if (giant) bottom = Math.max(bottom, half + giantFloor(surface));
        float rain = level.getRainLevel(partialTick), thunder = level.getThunderLevel(partialTick);
        var candidate = climate(type, Biome.Precipitation.RAIN, rain, thunder);
        if (bottom >= top || candidate.intensity() == 0 && candidate.thunder() == 0)
            return new Column(quiet(candidate.permanentClouds()), up, bottom, top);
        return WeatherColumns.resolve(level, surface, local, up, top, bottom, rain, thunder, candidate);
    }

    /** Block APIs can pass either a normal world position or an embedded plot block. */
    public static boolean isWaterRainAt(Level level, BlockPos pos) {
        if (!level.isRaining() || !PlanetaryWorld.isSurface(level)) return false;
        var host = Sable.HELPER.getContaining(level, pos);
        var point = new Vector3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        if (host != null) {
            // On Earth use plot coordinates directly, including during fast spin/chart crossings.
            for (var planet : GravityFields.planets(level)) if (planet.id().equals(host.getUniqueId())) {
                if (planet.type() != Celestial.EARTH) return false;
                var c = host.getPlot().getCenterBlock();
                point.sub(c.getX() + .5, c.getY() + .5, c.getZ() + .5);
                var here = new PlanetAtlas(host, planet, point, Math.abs(point.get(point.maxComponent())) - planet.side() * .5);
                return at(level, here, 1).precipitation() == Precipitation.RAIN;
            }
            // A block inside an independently moving ship needs the actual location in the parent world.
            host.logicalPose().transformPosition(point);
        }
        var here = PlanetAtlas.near(level, point.x, point.y, point.z);
        return here != null && here.planet().type() == Celestial.EARTH && at(level, here, 1).precipitation() == Precipitation.RAIN;
    }

    /** A short reproducible cloud flash. Game time is shared by clients, frozen captures and /tick freeze.
     * Windows on different faces and planets have independent phases/centres; not a damaging bolt. */
    public static float flash(Celestial type, Direction face, long tick) {
        if (type != Celestial.EARTH && !Atmosphere.giant(type)) return 0;
        long seed = cell(type, face, tick);
        int age = Math.floorMod(tick, FLASH_WINDOW) - (7 + (int) Long.remainderUnsigned(seed, FLASH_WINDOW - 18));
        return switch (age) { case 0 -> .82f; case 1 -> .34f; case 3 -> 1f; case 4 -> .42f; default -> 0f; };
    }
    public static float flash(Celestial type, long tick) { return flash(type, Direction.UP, tick); }

    public static Vector3d flashCenter(Celestial type, Direction face, long tick) {
        long bits = cell(type, face, tick);
        double u = ((bits >>> 18 & 0xffff) / 65535.0 - .5) * 1.50;
        double v = ((bits >>> 36 & 0xffff) / 65535.0 - .5) * 1.50;
        double sign = face.getAxisDirection().getStep();
        return switch (face.getAxis()) {
            case X -> new Vector3d(sign, u, v);
            case Y -> new Vector3d(u, sign, v);
            case Z -> new Vector3d(u, v, sign);
        };
    }

    private static long cell(Celestial type, Direction face, long tick) {
        return RandomSupport.mixStafford13((Math.floorDiv(tick, FLASH_WINDOW) * 0x9e3779b97f4a7c15L)
                ^ (long) type.id().hashCode() << 16 ^ (long) face.ordinal() * 0x632be59bd9b4e019L);
    }
}
