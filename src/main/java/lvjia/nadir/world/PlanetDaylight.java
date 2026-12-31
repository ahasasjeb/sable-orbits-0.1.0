package lvjia.nadir.world;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.Nadir;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player.BedSleepingProblem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.UUID;
import java.util.List;
import java.util.Map;

/** Position-dependent server daylight for faces that share the Overworld's clock. */
@EventBusSubscriber(modid = Nadir.ID)
public final class PlanetDaylight {
    private record Sunlight(double cosine, double brightness) {}

    private static final Map<UUID, Sunlight[]> SUNLIGHT = new HashMap<>();
    private static List<SystemSnapshot.Entry> previous = List.of();

    private PlanetDaylight() {}

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        previous = List.of();
        SUNLIGHT.clear();
    }

    @SubscribeEvent
    public static void refresh(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel ground) || !PlanetaryWorld.isSurface(ground)) return;
        var orbit = PlanetaryWorld.orbit(ground.getServer());
        if (orbit == null) return;
        var planets = GravityFields.planets(orbit);
        if (planets == previous) return;
        previous = planets;
        SUNLIGHT.clear();
        var sun = planets.stream().filter(body -> body.type() == Celestial.SUN).findFirst().orElse(null);
        if (sun == null) return;

        // Sample the centre of each face once per orbital snapshot. Light checks during mob
        // pathfinding and random block ticks never search the system or rotate a vector.
        var light = new Vector3d();
        for (var body : planets) {
            if (body.type().side <= 0) continue;
            body.rotation().transformInverse(sun.center().sub(body.center(), light));
            var samples = new Sunlight[6];
            for (Direction face : Direction.values()) {
                double dot = light.dot(face.getStepX(), face.getStepY(), face.getStepZ());
                double radius = body.side() * .5;
                double r2 = light.lengthSquared() - 2 * dot * radius + radius * radius;
                double cosine = body == sun || r2 <= 0 ? 1 : (dot - radius) / Math.sqrt(r2);
                samples[face.ordinal()] = new Sunlight(Math.clamp(cosine, -1, 1), exposure(r2));
            }
            SUNLIGHT.put(body.id(), samples);
        }
    }

    /** Inverse-square sunlight, compressed to Minecraft's small range of skylight levels. */
    public static double exposure(double distanceSquared) {
        double flux = Celestial.AU * Celestial.AU / distanceSquared;
        return Math.min(1, Math.log1p(10000 * flux) / Math.log1p(10000));
    }

    private static Sunlight sunlight(LevelReader reader, BlockPos pos) {
        if (!(reader instanceof ServerLevel level) || !PlanetaryWorld.isSurface(level)) return null;
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null) return null;
        var samples = SUNLIGHT.get(body.getUniqueId());
        if (samples == null) return null;
        var p = pos.subtract(body.getPlot().getCenterBlock());
        return samples[PlanetAtlas.normal(new Vector3d(p.getX(), p.getY(), p.getZ())).ordinal()];
    }

    public static int skyDarken(LevelReader reader, BlockPos pos) {
        Sunlight sun = sunlight(reader, pos);
        if (sun == null) return reader.getSkyDarken();
        // Level.updateSkyBrightness, using the actual Sun's elevation.
        Level level = (Level) reader;
        double rain = 1 - level.getRainLevel(1) * 5.0 / 16;
        double thunder = 1 - level.getThunderLevel(1) * 5.0 / 16;
        double daylight = sun.brightness * (0.5 + 2 * Math.clamp(sun.cosine, -0.25, 0.25));
        return (int) ((1 - daylight * rain * thunder) * 11);
    }

    public static float sensorAngle(Level level, BlockPos pos, float partial) {
        Sunlight sun = sunlight(level, pos);
        // Daylight detectors respond symmetrically to morning and evening.
        return sun == null ? level.getSunAngle(partial) : (float) Math.acos(sun.cosine);
    }

    public static boolean isDay(Level level, BlockPos pos) {
        var sun = sunlight(level, pos);
        if (sun == null) return level.isDay();
        // A dim noon in the outer system still counts as daytime.
        return sun.cosine > 0 && !level.isThundering();
    }

    @SubscribeEvent
    public static void startSleep(CanPlayerSleepEvent event) {
        if (!PlanetaryWorld.isSurface(event.getLevel()) || event.getProblem() != event.getVanillaProblem()) return;
        if (event.getProblem() != null && event.getProblem() != BedSleepingProblem.NOT_POSSIBLE_NOW) return;
        if (isDay(event.getLevel(), event.getPos())) {
            event.setProblem(BedSleepingProblem.NOT_POSSIBLE_NOW);
        } else if (event.getProblem() == BedSleepingProblem.NOT_POSSIBLE_NOW) {
            // The global daytime check returned before vanilla could check nearby monsters.
            var player = event.getEntity();
            AABB bounds = AABB.ofSize(Vec3.atBottomCenterOf(event.getPos()), 16, 10, 16);
            boolean unsafe = !player.isCreative() && !event.getLevel().getEntitiesOfClass(Monster.class, bounds,
                    monster -> monster.isPreventingPlayerRest(player)).isEmpty();
            event.setProblem(unsafe ? BedSleepingProblem.NOT_SAFE : null);
        }
    }

    @SubscribeEvent
    public static void continueSleep(CanContinueSleepingEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !PlanetaryWorld.isSurface(player.level())) return;
        if (event.getProblem() == null || event.getProblem() == BedSleepingProblem.NOT_POSSIBLE_NOW) {
            event.setContinueSleeping(!isDay(player.level(), player.blockPosition()));
        }
    }

    @SubscribeEvent
    public static void finishSleep(SleepFinishedTimeEvent event) {
        if (!(event.getLevel() instanceof ServerLevel ground) || !PlanetaryWorld.isSurface(ground)) return;
        long now = ground.getDayTime();
        long wake = now;
        for (ServerPlayer player : ground.players()) {
            if (!player.isSleeping()) continue;
            var surface = PlanetAtlas.near(player);
            if (surface == null || surface.planet().type() != Celestial.EARTH) continue;
            var face = PlanetAtlas.normal(surface.local());
            if (face.getAxis() != Direction.Axis.X) wake = Math.max(wake, nextDawn(face, now));
        }
        if (wake > now) event.setTimeAddition(wake);
    }

    static long nextDawn(Direction face, long now) {
        // EarthRotation advances one quarter-turn per 6,000 ticks. Wake slightly
        // after the local horizon crossing. Polar night ends with the season.
        int dawn = switch (face) {
            case UP -> 200;
            case NORTH -> 6200;
            case DOWN -> 12200;
            case SOUTH -> 18200;
            case EAST, WEST -> throw new IllegalArgumentException("A pole has no daily sunrise");
        };
        return now + Math.floorMod(dawn - now - 1, 24000) + 1;
    }
}
