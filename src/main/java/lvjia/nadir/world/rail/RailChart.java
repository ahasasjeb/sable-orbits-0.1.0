package lvjia.nadir.world.rail;

import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Map rail offsets, never absolute level coordinates. Each candidate keeps the
 * source chart through slope lookup; adjacent faces cannot form a false switch. */
public record RailChart(BlockPos center, SurfaceFrame frame) {
    public static final RailChart FLAT = new RailChart(null, SurfaceFrame.TOP);

    public static RailChart at(Level level, BlockPos pos) {
        BlockPos center = PlanetAtlas.planetCenter(level, pos);
        return center == null ? FLAT : new RailChart(center, SurfaceFrame.at(center, pos));
    }

    public boolean contains(BlockPos pos) {
        return center == null || SurfaceFrame.at(center, pos) == frame;
    }

    /** Vanilla builds a neighbor as if the plot had Y-up. Rotate that displacement once. */
    public BlockPos fold(BlockPos origin, BlockPos vanilla) {
        return frame == SurfaceFrame.TOP ? vanilla : frame.offset(origin,
                vanilla.getX() - origin.getX(), vanilla.getY() - origin.getY(), vanilla.getZ() - origin.getZ());
    }

    public static boolean sameColumn(BlockPos a, BlockPos b, Direction.Axis vertical) {
        return (vertical == Direction.Axis.X || a.getX() == b.getX())
                && (vertical == Direction.Axis.Y || a.getY() == b.getY())
                && (vertical == Direction.Axis.Z || a.getZ() == b.getZ());
    }

    public static boolean rigid(BlockGetter level, BlockPos support, SurfaceFrame frame) {
        return level.getBlockState(support).isFaceSturdy(level, support, frame.up, SupportType.RIGID);
    }

    public static AABB orientBox(AABB box, BlockPos pos, SurfaceFrame frame) {
        if (frame == SurfaceFrame.TOP) return box;
        Vec3 center = Vec3.atCenterOf(pos);
        Vec3 a = frame.rotate(box.minX-center.x, box.minY-center.y, box.minZ-center.z);
        Vec3 b = frame.rotate(box.maxX-center.x, box.maxY-center.y, box.maxZ-center.z);
        // Face rotations permute signed axes, so two opposite corners are exact.
        return new AABB(a, b).move(center);
    }
}
