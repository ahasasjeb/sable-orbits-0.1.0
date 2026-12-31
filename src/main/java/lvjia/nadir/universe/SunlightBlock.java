package lvjia.nadir.universe;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Project the photosphere into the parent world's separate block-light engine. */
public final class SunlightBlock extends AirBlock {
    private final Map<ServerLevel, Set<BlockPos>> sources = new WeakHashMap<>();

    public SunlightBlock() {
        super(Properties.of().replaceable().noCollission().noLootTable().pushReaction(PushReaction.DESTROY)
                .lightLevel(state -> 15));
    }

    public void update(ServerLevel level, ServerSubLevel sun, double side) {
        // Scheduled ticks remove leftover light cells after the last viewer leaves.
        if (level.players().isEmpty()) {
            sources.remove(level);
            return;
        }
        Set<BlockPos> next = new HashSet<>();
        if (sun != null && !sun.isRemoved()) {
            var pose = sun.logicalPose();
            Vector3d center = Celestial.center(sun, pose);
            double radius = side * .5;
            // A full photosphere would require hundreds of thousands of light
            // samples. Only project the patch within block-light reach of a viewer.
            for (var player : level.players()) {
                var offset = new Vector3d(player.getX(), player.getY() + OrbitalSpace.offset(player), player.getZ()).sub(center);
                pose.orientation().transformInverse(offset);
                int axis = offset.maxComponent();
                if (Math.abs(Math.abs(offset.get(axis)) - radius) > 16) continue;
                offset.setComponent(axis, Math.copySign(radius, offset.get(axis)));
                pose.orientation().transform(offset).add(center);
                offset.y -= OrbitalSpace.offset(player);
                BlockPos pos = BlockPos.containing(offset.x, offset.y, offset.z);
                if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) {
                    level.setBlock(pos, defaultBlockState(), Block.UPDATE_CLIENTS);
                    level.scheduleTick(pos, this, 40);
                }
                if (state.isAir() || state.is(this)) next.add(pos);
            }
        }
        Set<BlockPos> previous = sources.put(level, next);
        if (previous != null) {
            previous.removeAll(next);
            for (BlockPos pos : previous) {
                if (level.hasChunkAt(pos) && level.getBlockState(pos).is(this)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    // Scheduled ticks are persisted, so an unloaded old light cell also clears on reload.
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (sources.getOrDefault(level, Set.of()).contains(pos)) level.scheduleTick(pos, this, 40);
        else level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
    }
}
