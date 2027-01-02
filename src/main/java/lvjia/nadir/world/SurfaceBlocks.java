package lvjia.nadir.world;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import net.minecraft.core.Direction;
import lvjia.nadir.world.rail.PlanetCartScope;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.*;

import java.util.List;

/** Position-dependent orientation, not a mutation of globally interned vanilla states. */
public final class SurfaceBlocks {
    private SurfaceBlocks() {}

    public static boolean upright(BlockState s) {
        Block b = s.getBlock();
        return b instanceof BushBlock || b instanceof GrowingPlantBlock || b instanceof SugarCaneBlock
                || b instanceof CactusBlock || b instanceof BambooStalkBlock || b instanceof BambooSaplingBlock
                || b instanceof SnowyDirtBlock || b instanceof FarmBlock || b instanceof DirtPathBlock
                || b instanceof CarpetBlock || b instanceof SnowLayerBlock || b instanceof SlabBlock || b instanceof StairBlock
                || b == Blocks.LADDER || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof BaseTorchBlock
                || b instanceof CocoaBlock || b instanceof HangingRootsBlock || b instanceof SporeBlossomBlock
                || b instanceof VineBlock || b instanceof BigDripleafBlock || b instanceof BigDripleafStemBlock
                || b instanceof LanternBlock || b instanceof FlowerPotBlock || b instanceof CakeBlock
                || b instanceof AbstractCandleBlock || b instanceof StandingSignBlock || b instanceof WallSignBlock
                || (b instanceof BaseRailBlock && PlanetCartScope.stockRail(s));
    }

    public static boolean partialOccluder(BlockState s) {
        var b = s.getBlock();
        return b instanceof FarmBlock || b instanceof DirtPathBlock || b instanceof SnowLayerBlock
                || b instanceof SlabBlock || b instanceof StairBlock || b instanceof TrapDoorBlock || b instanceof DoorBlock
                || b instanceof CakeBlock || b instanceof CandleCakeBlock || b instanceof StandingSignBlock || b instanceof WallSignBlock;
    }

    /** Generated trees/pillars, six-direction devices, and six-way attachments.
     * Player-placed six-direction blocks already hold their actual clicked axis. */
    public static BlockState fold(BlockState state, SurfaceFrame frame) {
        return transform(state,frame,false);
    }

    public static BlockState unfold(BlockState state, SurfaceFrame frame) {
        return transform(state,frame,true);
    }

    private static BlockState transform(BlockState state, SurfaceFrame frame, boolean inverse) {
        if (frame == SurfaceFrame.TOP) return state;
        var s = state;
        if (s.hasProperty(BlockStateProperties.AXIS)) {
            var local = Direction.fromAxisAndDirection(s.getValue(BlockStateProperties.AXIS), Direction.AxisDirection.POSITIVE);
            s = s.setValue(BlockStateProperties.AXIS, (inverse ? frame.toLocal(local) : frame.toPlot(local)).getAxis());
        }
        if (s.hasProperty(BlockStateProperties.FACING)) {
            s = s.setValue(BlockStateProperties.FACING, inverse ? frame.toLocal(s.getValue(BlockStateProperties.FACING)) : frame.toPlot(s.getValue(BlockStateProperties.FACING)));
        }
        if (s.hasProperty(BlockStateProperties.UP) && s.hasProperty(BlockStateProperties.DOWN)
                && s.hasProperty(BlockStateProperties.NORTH) && s.hasProperty(BlockStateProperties.SOUTH)
                && s.hasProperty(BlockStateProperties.EAST) && s.hasProperty(BlockStateProperties.WEST)) {
            for (var direction : Direction.values()) s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(inverse ? frame.toLocal(direction) : frame.toPlot(direction)),
                    state.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(direction)));
        }
        return s;
    }

    // Bounded identity caches: unstable mod/plant shapes may allocate per location.
    private static final List<Cache<VoxelShape,VoxelShape>> SHAPES = java.util.Arrays.stream(SurfaceFrame.values())
            .map(f -> CacheBuilder.newBuilder().maximumSize(512).weakKeys().<VoxelShape,VoxelShape>build()).toList();

    public static VoxelShape orient(VoxelShape shape, SurfaceFrame frame) {
        if (frame == SurfaceFrame.TOP || shape.isEmpty() || shape == Shapes.block()) return shape;
        var cache = SHAPES.get(frame.ordinal());
        var known = cache.getIfPresent(shape);
        if (known != null) return known;
        return cache.asMap().computeIfAbsent(shape, s -> {
            VoxelShape[] out = {Shapes.empty()};
            s.forAllBoxes((x0,y0,z0,x1,y1,z1)-> {
                var a=frame.rotate(x0-.5,y0-.5,z0-.5); var b=frame.rotate(x1-.5,y1-.5,z1-.5);
                out[0]=Shapes.joinUnoptimized(out[0], Shapes.box(.5+Math.min(a.x,b.x),.5+Math.min(a.y,b.y),.5+Math.min(a.z,b.z),
                        .5+Math.max(a.x,b.x),.5+Math.max(a.y,b.y),.5+Math.max(a.z,b.z)),BooleanOp.OR);
            });
            return out[0].optimize();
        });
    }
}
