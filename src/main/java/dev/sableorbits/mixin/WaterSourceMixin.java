package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LiquidBlock.class)
abstract class WaterSourceMixin {
    @Inject(method = "onPlace", at = @At("HEAD"), cancellable = true)
    private void skipInitialFlow(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved, CallbackInfo ci) {
        if (state.is(Blocks.WATER) && SableOrbits.waterPlanet(level, pos)) ci.cancel();
    }
}
