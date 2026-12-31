package lvjia.nadir.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/** Read the neighbourhood in the fluid's frame. Vanilla can then compute
 * surface slopes, flow vectors, texture coordinates and light in local XZ. */
public record FluidView(BlockAndTintGetter source, BlockPos origin, SurfaceFrame frame) implements BlockAndTintGetter {
    private BlockPos map(BlockPos pos) {
        if (pos == origin) return pos;
        int x = pos.getX() - origin.getX();
        int y = pos.getY() - origin.getY();
        int z = pos.getZ() - origin.getZ();
        return origin.offset(SurfaceFrame.component(frame.toLocal(Direction.EAST), x, y, z),
                SurfaceFrame.component(frame.toLocal(Direction.UP), x, y, z),
                SurfaceFrame.component(frame.toLocal(Direction.SOUTH), x, y, z));
    }

    public Vec3 rotate(Vec3 local) {
        return new Vec3(component(Direction.EAST, local), component(Direction.UP, local), component(Direction.SOUTH, local));
    }

    private double component(Direction axis, Vec3 local) {
        var direction = frame.toLocal(axis);
        return local.get(direction.getAxis()) * direction.getAxisDirection().getStep();
    }

    @Override public BlockState getBlockState(BlockPos pos) { return source.getBlockState(map(pos)); }
    @Override public FluidState getFluidState(BlockPos pos) { return source.getFluidState(map(pos)); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return source.getBlockEntity(map(pos)); }
    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return source.getBlockTint(map(pos), resolver); }
    @Override public int getBrightness(LightLayer layer, BlockPos pos) { return source.getBrightness(layer, map(pos)); }
    @Override public int getRawBrightness(BlockPos pos, int sky) { return source.getRawBrightness(map(pos), sky); }
    @Override public LevelLightEngine getLightEngine() { return source.getLightEngine(); }
    @Override public int getHeight() { return source.getHeight(); }
    @Override public int getMinBuildHeight() { return source.getMinBuildHeight(); }

    @Override
    public float getShade(Direction direction, boolean shade) {
        var axis = switch (direction.getAxis()) {
            case X -> frame.east;
            case Y -> frame.up;
            case Z -> frame.south;
        };
        return source.getShade(direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? axis : axis.getOpposite(), shade);
    }
}
