package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractMinecart.class)
abstract class SpaceCartMixin {
    @Inject(method = "getDragAir", at = @At("HEAD"), cancellable = true)
    private void coastInVacuum(CallbackInfoReturnable<Double> result) {
        if (SableOrbits.isSpace(((AbstractMinecart) (Object) this).level())) result.setReturnValue(1.0);
    }
}
