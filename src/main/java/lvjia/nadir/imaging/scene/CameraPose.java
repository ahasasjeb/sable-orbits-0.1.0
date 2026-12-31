package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A local camera lens on a real block face, resolved to parent space at the shutter. */
public record CameraPose(Vector3d eye, Quaterniond rotation, boolean orbital) {
    public static CameraPose of(ServerLevel level, BlockPos pos, Direction facing,
                                double yaw, double pitch, double roll) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Shutter must run on server thread");
        var container = SubLevelContainer.getContainer(level);
        var chunk = new ChunkPos(pos);
        Pose3dc pose = null;
        if (container != null && container.inBounds(chunk)) {
            var plot = container.getPlot(chunk);
            if (plot == null || plot.getSubLevel().isRemoved())
                throw new IllegalArgumentException("Camera storage plot is not loaded");
            pose = plot.getSubLevel().logicalPose();
            var resolved = local(pos, facing, yaw, pitch, roll, pose);
            boolean orbital = PlanetaryWorld.inOrbit(level, resolved.eye.x, resolved.eye.z);
            OrbitalSpace.global(plot.getSubLevel(), resolved.eye);
            return new CameraPose(resolved.eye, resolved.rotation, orbital);
        }
        var resolved = local(pos, facing, yaw, pitch, roll, null);
        if (!PlanetaryWorld.inOrbit(level, pos.getX(), pos.getZ())) return resolved;
        return new CameraPose(resolved.eye, resolved.rotation, true);
    }

    static CameraPose local(BlockPos pos, Direction facing, double yaw, double pitch, double roll, Pose3dc pose) {
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch) || !Double.isFinite(roll))
            throw new IllegalArgumentException("Expected finite camera yaw, pitch and roll");
        // The pupil stays on the physical face. Rotating the optics never teleports
        // the sampling origin. The small offset avoids intersecting that face at t=0.
        double offset = .5 + 1.0 / 256;
        var eye = new Vector3d(pos.getX() + .5 + facing.getStepX() * offset,
                pos.getY() + .5 + facing.getStepY() * offset, pos.getZ() + .5 + facing.getStepZ() * offset);
        var rotation = switch (facing) {
            case NORTH -> new Quaterniond();
            case SOUTH -> new Quaterniond().rotateY(Math.PI);
            case EAST -> new Quaterniond().rotateY(-Math.PI / 2);
            case WEST -> new Quaterniond().rotateY(Math.PI / 2);
            case UP -> new Quaterniond().rotateX(Math.PI / 2);
            case DOWN -> new Quaterniond().rotateX(-Math.PI / 2);
        };
        rotation.rotateY(-radians(yaw)).rotateX(radians(pitch)).rotateZ(radians(roll));
        if (pose != null) {
            pose.transformPosition(eye);
            rotation.premul(pose.orientation()).normalize();
        }
        return new CameraPose(eye, rotation, false);
    }

    private static double radians(double degrees) {
        return Math.toRadians(Math.IEEEremainder(degrees, 360));
    }
}
