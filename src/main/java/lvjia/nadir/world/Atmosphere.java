package lvjia.nadir.world;

import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3f;

import static lvjia.nadir.universe.Celestial.*;

/** Shared optical and physical profiles. Altitudes start at the reference radius (1 bar for giants). */
public final class Atmosphere {
    public static final double KM_PER_BLOCK = Celestial.EARTH.side * OrbitMath.KM_PER_BLOCK / 2048;
    static final int CORE_Y = -56;
    private static final double EARTH_DENSITY = 1.225;

    public enum Layer {
        VACUUM, EXOSPHERE, AIR, CARBON_DIOXIDE, NITROGEN, PLASMA, HYDROGEN_HELIUM,
        AMMONIA_CLOUD, METHANE_CLOUD, SULFIDE_CLOUD, WATER_CLOUD,
        DENSE_HYDROGEN, METALLIC_HYDROGEN, HOT_ICE_MIXTURE, DILUTE_CORE, CORE
    }

    /** Density relative to terrestrial sea level. Optical opacity and drag are dimensionless, colours are RGB. */
    public record Sample(double pressureBar, double density, double opacity, double drag,
                         int skyColor, int fogColor, Layer layer) {}

    private static final Sample VACUUM = new Sample(0, 0, 0, 0, 0, 0, Layer.VACUUM);

    // Reference pressure (bar), density (kg/m³) and scale height (km) based on
    // NASA planetary fact sheets, Huygens, Voyager and New Horizons. The optical
    // ranges are art-directed for block terrain. Trace atmospheres vary greatly.
    private record Profile(double pressure, double density, double scaleHeight, double hazeKm,
                           double opacity, int sky, int fog, Layer layer) {}

    private static final Profile[] PROFILES = new Profile[Celestial.values().length];
    static {
        PROFILES[EARTH.ordinal()] = new Profile(1.01325, EARTH_DENSITY, 8.5, 264 * KM_PER_BLOCK, 1, 0x78a7ff, 0xc0d8ff, Layer.AIR);
        PROFILES[VENUS.ordinal()] = new Profile(92, 65, 15.9, 185, 1, 0xd69643, 0xf3b55b, Layer.CARBON_DIOXIDE);
        PROFILES[MARS.ordinal()] = new Profile(.00636, .016, 11, 100, .52, 0xd7805a, 0xe4a875, Layer.CARBON_DIOXIDE);
        PROFILES[TITAN.ordinal()] = new Profile(1.467, 5.43, 22, 485, 1, 0xb9742d, 0xe5a75c, Layer.NITROGEN);
        PROFILES[PLUTO.ordinal()] = new Profile(13e-6, .0001, 18, 185, .12, 0x4e81d9, 0x7cabec, Layer.NITROGEN);
        PROFILES[TRITON.ordinal()] = new Profile(14e-6, .00012, 16, 145, .08, 0x5d8fb9, 0x93b7d8, Layer.NITROGEN);
        PROFILES[MERCURY.ordinal()] = new Profile(5e-15, 1e-14, 90, 0, 0, 0, 0, Layer.EXOSPHERE);
        PROFILES[MOON.ordinal()] = new Profile(3e-15, 5e-15, 50, 0, 0, 0, 0, Layer.EXOSPHERE);
        PROFILES[IO.ordinal()] = new Profile(4e-9, 2e-8, 12, 70, .015, 0x916230, 0xac865a, Layer.EXOSPHERE);
        PROFILES[EUROPA.ordinal()] = new Profile(1e-11, 4e-11, 20, 0, 0, 0, 0, Layer.EXOSPHERE);
        PROFILES[GANYMEDE.ordinal()] = new Profile(1e-12, 3e-12, 27, 0, 0, 0, 0, Layer.EXOSPHERE);
        PROFILES[CALLISTO.ordinal()] = new Profile(7.5e-12, 2.6e-11, 23, 0, 0, 0, 0, Layer.EXOSPHERE);
        PROFILES[SUN.ordinal()] = new Profile(.12, .0003, 140, 1900, 1, 0xffcf7a, 0xffac43, Layer.PLASMA);
        PROFILES[JUPITER.ordinal()] = new Profile(1, .16, 27, 280, 1, 0xe6c39e, 0xeebc8f, Layer.HYDROGEN_HELIUM);
        PROFILES[SATURN.ordinal()] = new Profile(1, .19, 59.5, 560, 1, 0xf4d697, 0xeed39e, Layer.HYDROGEN_HELIUM);
        PROFILES[URANUS.ordinal()] = new Profile(1, .42, 27.7, 285, 1, 0x82dada, 0x70bec4, Layer.HYDROGEN_HELIUM);
        PROFILES[NEPTUNE.ordinal()] = new Profile(1, .45, 19.7, 235, 1, 0x4d80d0, 0x648fd3, Layer.HYDROGEN_HELIUM);
    }

    private Atmosphere() {}

    public static boolean giant(Celestial body) {
        return body == JUPITER || body == SATURN || body == URANUS || body == NEPTUNE;
    }

    public static Sample sample(Celestial body, double y) {
        double depth = 64 - y;
        if (depth > 0 && giant(body)) return interior(body, depth);
        return atAltitude(body, -depth * KM_PER_BLOCK);
    }

    /** Signed distance from the surface of the playable cube, in plot blocks.
     * Map the entire column down to the compact core onto the pressure knots. */
    public static Sample terrain(Celestial body, double altitude) {
        if (altitude < 0 && giant(body)) {
            return interior(body, -altitude / terrainScale(body));
        }
        return atAltitude(body, altitude * TERRAIN_KM);
    }

    private static double terrainScale(Celestial body) {
        return (body.width() / 2 - body.solidRadius()) / (double) (64 - CORE_Y);
    }

    static double cloudDepth(Celestial body, Layer layer) {
        for (Depth knot : iceGiant(body) ? ICE : GAS) {
            if (knot.layer == layer) return Math.ceil(knot.blocks * terrainScale(body));
        }
        throw new IllegalArgumentException("No cloud deck for " + layer);
    }

    public static double hazeHeight(Celestial body, boolean terrain) {
        Profile profile = PROFILES[body.ordinal()];
        if (profile == null || profile.opacity < .05 || body == SUN) return 0;
        if (!terrain) return Math.min(body.radiusKm() * .07, profile.hazeKm) / OrbitMath.KM_PER_BLOCK;
        return switch (body) {
            case EARTH -> 13;
            case JUPITER, SATURN, URANUS, NEPTUNE -> 7;
            case TITAN, VENUS -> 5;
            default -> Math.min(2, profile.hazeKm / TERRAIN_KM);
        };
    }

    /** Shared by both projections. Only the exit faces of each layer are
     * drawn, so opaque terrain and the main cloud deck mask the centre. */
    public record Limb(double half, double height, int bands, int color, double opacity) {
        public double radius(int band) { return half + height * band / bands; }

        public int alpha(int band, int corner, Vector3f light) {
            int x = (corner & 1) * 2 - 1, y = (corner & 2) - 1, z = (corner & 4) / 2 - 1;
            double sun = Math.clamp(.55 + .58 * light.dot(x, y, z), .12, 1);
            return (int) Math.round(480 * opacity * (1 - (double) band / bands) * sun / bands);
        }
    }

    public static Limb limb(Celestial type, boolean terrain, double distance, double focalPixels) {
        double height = hazeHeight(type, terrain);
        double side = terrain ? type.width() : type.side;
        if (height <= 0 || side * focalPixels < 10 * distance) return null;
        var air = atAltitude(type, 0);
        int bands = Math.clamp((int) Math.ceil(height * focalPixels / distance), 4, 24);
        return new Limb(side * .5, height, bands, air.skyColor(), type == EARTH ? .55 : air.opacity());
    }

    public static Sample atAltitude(Celestial body, double km) {
        Profile profile = PROFILES[body.ordinal()];
        if (profile == null) return VACUUM;
        if (km < 0 && giant(body)) {
            // Compress the enormous interiors logarithmically below the cloud deck.
            double depth = 120 * Math.log1p(-km / profile.scaleHeight)
                    / Math.log1p(body.radiusKm() / profile.scaleHeight);
            return interior(body, depth);
        }
        double altitude = Math.max(0, km);
        double opticalRange = profile.hazeKm;
        if (altitude >= 40 * profile.scaleHeight && altitude >= opticalRange) return VACUUM;
        double fraction = Math.exp(-altitude / profile.scaleHeight);
        double density = profile.density / EARTH_DENSITY * fraction;
        // Keep normal Minecraft mountain skies. Only the optical range is
        // stretched, while the pressure and density retain their physical units.
        double t = opticalRange == 0 ? 1 : Math.min(1, altitude / opticalRange);
        double alpha = profile.opacity * (1 - t * t * (3 - 2 * t));
        Layer layer = profile.layer;
        if (giant(body) && fraction >= .4) layer = iceGiant(body) ? Layer.METHANE_CLOUD : Layer.AMMONIA_CLOUD;
        return new Sample(profile.pressure * fraction, density, alpha, density / (1 + density),
                profile.sky, profile.fog, layer);
    }

    private static boolean iceGiant(Celestial body) {
        return body == URANUS || body == NEPTUNE;
    }

    public static void orbitDrag(Entity entity, SystemSnapshot.Entry planet, double dx, double dy, double dz) {
        Profile profile = PROFILES[planet.type().ordinal()];
        if (profile == null || entity.isNoGravity()) return;
        Vector3d local = planet.rotation().transformInverse(new Vector3d(dx, dy, dz));
        double altitude = Math.abs(local.get(local.maxComponent())) - planet.side() * .5;
        double km = altitude * (planet.mass() > 0 ? TERRAIN_KM : OrbitMath.KM_PER_BLOCK);
        if (km > 24 * profile.scaleHeight) return;
        double drag = atAltitude(planet.type(), Math.max(0, km)).drag;
        var v = planet.velocity();
        entity.setDeltaMovement(entity.getDeltaMovement().lerp(new Vec3(v.x / 20, v.y / 20, v.z / 20), .12 * drag));
    }

    // Layer order follows the NASA gas- and ice-giant models. The interior pressure
    // and density knots are illustrative, not a measured equation of state.
    private record Depth(int blocks, double bar, double density, int color, Layer layer) {}

    private static final Depth[] GAS = {
            new Depth(10, 2, .30, 0xc78d62, Layer.SULFIDE_CLOUD),
            new Depth(22, 6, .78, 0x8f807c, Layer.WATER_CLOUD),
            new Depth(33, 20, 1.7, 0x58616e, Layer.HYDROGEN_HELIUM),
            new Depth(54, 1200, 29, 0x295073, Layer.DENSE_HYDROGEN),
            new Depth(90, 2.5e6, 750, 0x5d7487, Layer.METALLIC_HYDROGEN),
            new Depth(120, 25e6, 4200, 0x705042, Layer.CORE)
    };
    private static final Depth[] ICE = {
            new Depth(10, 2, .75, 0x467caf, Layer.SULFIDE_CLOUD),
            new Depth(24, 12, 3, 0x2c547b, Layer.WATER_CLOUD),
            new Depth(42, 160, 18, 0x183752, Layer.HYDROGEN_HELIUM),
            new Depth(68, 4e4, 600, 0x237886, Layer.HOT_ICE_MIXTURE),
            new Depth(120, 6e6, 3800, 0x563e46, Layer.CORE)
    };

    static Layer layer(Celestial body, int y) {
        int depth = 64 - y;
        // Juno favours a heavy-element gradient in the metallic fluid.
        // Use a permeable mixture all the way down to the build limit.
        if (body == JUPITER && depth >= 108) return Layer.DILUTE_CORE;
        var strata = iceGiant(body) ? ICE : GAS;
        for (int i = strata.length - 1; i >= 0; i--) {
            if (depth >= strata[i].blocks) return strata[i].layer;
        }
        return iceGiant(body) ? Layer.METHANE_CLOUD : Layer.AMMONIA_CLOUD;
    }

    private static Sample interior(Celestial body, double depth) {
        Profile profile = PROFILES[body.ordinal()];
        var strata = iceGiant(body) ? ICE : GAS;
        int i = 0;
        while (i < strata.length - 1 && depth > strata[i].blocks) i++;
        Depth end = strata[i];
        Depth start = i == 0 ? null : strata[i - 1];
        int previous = start == null ? 0 : start.blocks;
        double t = Math.min(1, (depth - previous) / (end.blocks - previous));
        double pressure = logBlend(start == null ? 1 : start.bar, end.bar, t);
        double density = logBlend(start == null ? profile.density : start.density, end.density, t) / EARTH_DENSITY;
        int sky = blend(start == null ? profile.sky : start.color, end.color, t);
        int fog = blend(start == null ? profile.fog : start.color, end.color, t);
        Layer layer = layer(body, 64 - (int) Math.floor(depth));
        return new Sample(pressure, density, 1, density / (1 + density), sky, fog, layer);
    }

    private static double logBlend(double from, double to, double t) {
        return from * Math.pow(to / from, t);
    }

    private static int blend(int from, int to, double t) {
        int color = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = from >> shift & 255;
            int b = to >> shift & 255;
            color |= (int) Math.round(a + (b - a) * t) << shift;
        }
        return color;
    }
}
