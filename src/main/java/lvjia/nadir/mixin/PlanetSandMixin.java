package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetGrains;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FallingBlock.class)
abstract class PlanetSandMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void settleInPlot(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (PlanetGrains.step(level, pos, state)) {
            ci.cancel();
            return;
        }
        // Preserve the previous non-grain behaviour, but never move a block entity as a bare state.
        var face = PlanetAtlas.earthFace(level, pos);
        if (face == null || face == Direction.UP || state.hasBlockEntity()) return;
        ci.cancel();
        var below = pos.relative(face.getOpposite());
        var target = level.getBlockState(below);
        if (target.hasBlockEntity() || !target.isAir() && !target.liquid()) return;
        if (level.setBlockAndUpdate(below, state)) level.setBlockAndUpdate(pos, target);
    }
}
