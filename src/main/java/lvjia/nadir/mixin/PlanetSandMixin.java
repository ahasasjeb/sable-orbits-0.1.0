package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetAtlas;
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
        var face = PlanetAtlas.earthFace(level, pos);
        if (face == null || face == Direction.UP) return;
        ci.cancel();
        var below = pos.relative(face.getOpposite());
        var target = level.getBlockState(below);
        if (!target.isAir() && !target.liquid()) return;
        // Advance by one cell per scheduled tick. Both cells are in the same
        // plot, including when the planet rotates between updates.
        if (level.setBlockAndUpdate(below, state)) level.setBlockAndUpdate(pos, target);
    }
}
