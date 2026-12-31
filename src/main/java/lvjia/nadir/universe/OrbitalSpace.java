package lvjia.nadir.universe;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.PlanetTravel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Only the vertical coordinate needs rebasing at Minecraft build limits. */
public final class OrbitalSpace {
    public static final double PLANE = 192;
    private static final double BAND = 512;
    private static final double LAB_BAND = 1408;
    private static final String OFFSET = "sable_orbits:orbital_y";

    private OrbitalSpace() {}

    public static double offset(double globalY) {
        return BAND * Math.floor((globalY - PLANE) / BAND + .5);
    }

    public static double offset(Level level, double globalY) {
        return PlanetaryWorld.isSurface(level) ? offset(globalY) : labOffset(globalY);
    }

    static double labOffset(double y) {
        return LAB_BAND * Math.floor((y - PLANE) / LAB_BAND + .5);
    }

    public static boolean active(ServerSubLevel body) {
        var p = body.logicalPose().position();
        return PlanetaryWorld.inOrbit(body.getLevel(), p.x, p.z);
    }

    // A hull on the far side of a planet can cross a height band before its
    // host. Both colliders must occupy the same Rapier scene coordinates.
    static double localShift(ServerLevel level, double x, double y, double z, double current) {
        if (Math.abs(y - PLANE) < BAND * .5 - 150) return 0;
        double best = Double.POSITIVE_INFINITY;
        double shift = offset(y);
        for (var planet : GravityFields.planets(level)) {
            double distance = planet.center().distanceSquared(x, y + current, z);
            double range = planet.side() * .87 + 38;
            if (distance >= best || distance > range * range) continue;
            var plot = SubLevelContainer.getContainer(level).getSubLevel(planet.id());
            if (plot == null) continue;
            var motion = ((OrbitPrecision.Plot) plot.getPlot()).sableOrbits$motion();
            if (motion == null) continue;
            best = distance;
            shift = motion.yOffset - current;
        }
        return shift;
    }

    public static Vector3d local(Level level, Vector3d global) {
        return new Vector3d(global.x, global.y - offset(level, global.y), global.z);
    }

    public static Vector3d global(SubLevel body, Vector3d point) {
        if (body instanceof ServerSubLevel && body.getPlot() instanceof OrbitPrecision.Plot plot) {
            var state = plot.sableOrbits$motion();
            var origin = body.logicalPose().position();
            if (state != null) {
                point.sub(origin).add(state.position);
                point.y += state.yOffset;
            }
        }
        return point;
    }

    public static Vector3d velocity(ServerSubLevel body, PhysicsPipeline pipeline, Vector3d result) {
        pipeline.getLinearVelocity(body, result);
        var motion = ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion();
        if (motion != null) result.add(motion.remainder);
        return result;
    }

    public static double offset(Entity entity) {
        return entity.getPersistentData().getDouble(OFFSET);
    }

    public static Vec3 position(Entity entity) {
        return new Vec3(entity.getX(), entity.getY() + offset(entity), entity.getZ());
    }

    public static void setOffset(Entity entity, double offset) {
        if (offset == 0) entity.getPersistentData().remove(OFFSET);
        else entity.getPersistentData().putDouble(OFFSET, offset);
    }

    public static void teleport(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        double shift = offset(level, y);
        player.teleportTo(level, x, y - shift, z, yaw, pitch);
        if (player.level() == level) {
            setOffset(player, shift);
            PlanetTravel.syncFrame(player);
        }
    }

    public static void wrap(Entity entity) {
        var support = Sable.HELPER.getTrackingOrVehicleSubLevel(entity);
        if (support instanceof ServerSubLevel ship) {
            var state = ((OrbitPrecision.Plot) ship.getPlot()).sableOrbits$motion();
            if (state != null) {
                align(entity, state);
                return;
            }
        }
        double shift = entity.level() instanceof ServerLevel level && PlanetaryWorld.isSurface(level)
                ? localShift(level, entity.getX(), entity.getY(), entity.getZ(), offset(entity))
                : offset(entity.level(), entity.getY());
        shift(entity, shift);
    }

    // The passenger's feet can cross a band before the hull's mass center.
    // Keep the entire assembly in its hull's chart until the hull moves.
    private static void align(Entity entity, OrbitPrecision state) {
        shift(entity, state.yOffset - offset(entity));
    }

    static void wrapCrew(ServerSubLevel ship, OrbitPrecision state) {
        var bounds = ship.boundingBox().toMojang().inflate(2);
        for (var rider : ship.getLevel().getEntities((Entity) null, bounds,
                e -> Sable.HELPER.getTrackingOrVehicleSubLevel(e) == ship && Sable.HELPER.getContaining(e) == null)) {
            align(rider, state);
        }
    }

    private static void shift(Entity entity, double shift) {
        if (shift == 0) return;
        Vec3 velocity = entity.getDeltaMovement();
        setOffset(entity, offset(entity) + shift);
        entity.teleportTo(entity.getX(), entity.getY() - shift, entity.getZ());
        if (entity instanceof ServerPlayer player) PlanetTravel.syncFrame(player);
        entity.setDeltaMovement(velocity);
        entity.hurtMarked = true;
    }

    /** Player-built plots inherit the local chart of the builder. */
    public static void attach(ServerSubLevel body, double shift) {
        if (!active(body)) return;
        var pipeline = SubLevelContainer.getContainer(body.getLevel()).physicsSystem().getPipeline();
        var state = new OrbitPrecision(body.logicalPose().position(), pipeline.getLinearVelocity(body, new Vector3d()));
        state.yOffset = shift;
        ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion(state);
    }

    public static void detach(ServerSubLevel body) {
        ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion(null);
    }
}
