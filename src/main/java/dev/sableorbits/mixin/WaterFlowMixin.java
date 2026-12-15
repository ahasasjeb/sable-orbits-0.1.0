package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
abstract class WaterFlowMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void keepWaterCube(Level level, BlockPos pos, FluidState state, CallbackInfo ci) {
        if (state.is(FluidTags.WATER) && SableOrbits.waterPlanet(level, pos)) ci.cancel();
    }
}
