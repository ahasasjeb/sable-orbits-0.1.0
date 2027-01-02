package lvjia.nadir.world;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

/** Coordinates in a single moving planet plot, relative to the centre of its core. */
public record PlanetAtlas(SubLevel body, SystemSnapshot.Entry planet, Vector3d local, double altitude) {
    public static PlanetAtlas near(Entity entity) {
        double y = entity.getY();
        if (entity instanceof Player) y += SurfaceWalker.RADIUS;
        return near(entity.level(), entity.getX(), y, entity.getZ());
    }

    public static PlanetAtlas near(Level level, double x, double y, double z) {
        if (!PlanetaryWorld.isSurface(level)) return null;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        PlanetAtlas closest = null;
        for (var entry : GravityFields.planets(level)) {
            double half = entry.side() * .5;
            double range = entry.type() == Celestial.EARTH ? 22 : 5;
            double reach = half + range;
            double dx = x - entry.center().x, dz = z - entry.center().z;
            if (dx * dx + dz * dz > 3 * (reach + 3) * (reach + 3)) continue;
            var body = container.getSubLevel(entry.id());
            if (body == null || body.isRemoved()) continue;
            // Use the live pose for both prediction and collision. The network
            // snapshot may be four ticks behind a fast moving planet.
            var pose = body.logicalPose();
            if (pose.position().distanceSquared(x, y, z) > 3 * reach * reach) continue;
            var anchor = body.getPlot().getCenterBlock();
            var local = pose.transformPositionInverse(new Vector3d(x, y, z))
                    .sub(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
            double altitude = Math.abs(local.get(local.maxComponent())) - half;
            if (altitude <= range && (closest == null || altitude < closest.altitude)) {
                closest = new PlanetAtlas(body, entry, local, altitude);
            }
        }
        return closest;
    }

    public static Direction normal(Vector3d point) {
        return switch (point.maxComponent()) {
            case 0 -> point.x > 0 ? Direction.EAST : Direction.WEST;
            case 1 -> point.y > 0 ? Direction.UP : Direction.DOWN;
            default -> point.z > 0 ? Direction.SOUTH : Direction.NORTH;
        };
    }

    /** Plot coordinates are stable while the planet moves and spins. */
    public static BlockPos planetCenter(Level level, BlockPos pos) {
        if (!PlanetaryWorld.isSurface(level)) return null;
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null) return null;
        if (body.getPlot() instanceof PlanetTerrain.Mass plot && plot.sableOrbits$earth()) {
            return body.getPlot().getCenterBlock();
        }
        for (var planet : GravityFields.planets(level)) {
            if (planet.side() > 0 && planet.id().equals(body.getUniqueId())) return body.getPlot().getCenterBlock();
        }
        return null;
    }

    public static SurfaceFrame frame(Level level, BlockPos pos) {
        var center = planetCenter(level, pos);
        return center == null ? null : SurfaceFrame.at(center, pos);
    }

    public static Direction earthFace(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel) || !PlanetaryWorld.isSurface(level)) return null;
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null || !(body.getPlot() instanceof PlanetTerrain.Mass plot) || !plot.sableOrbits$earth()) return null;
        return SurfaceFrame.at(body.getPlot().getCenterBlock(), pos).up;
    }

    /** Smooth maximum of the three signed face distances. At a corner all
     * three axes contribute, so the turn has no axis-order discontinuity. */
    public static Vector3d up(Vector3d p) {
        double max = Math.abs(p.get(p.maxComponent()));
        if (max < 1e-8) return new Vector3d(0, 1, 0);
        double blend = Math.min(max, .85);
        return new Vector3d(weight(p.x, max, blend), weight(p.y, max, blend),
                weight(p.z, max, blend)).normalize();
    }

    private static double weight(double axis, double max, double blend) {
        double t = Math.max(0, 1 - (max - Math.abs(axis)) / blend);
        return Math.copySign(t * t * (3 - 2 * t), axis);
    }

    public Vector3d worldUp() {
        return body.logicalPose().orientation().transform(up(local));
    }

    public double gravity() {
        double radius = planet.side() * .5;
        double falloff = radius / (radius + Math.max(0, altitude));
        double strength = planet.type().surfaceGravityRatio() * planet.mass() / planet.type().coreMass;
        return Math.clamp(strength, .15, 2.5) * falloff * falloff;
    }
}
