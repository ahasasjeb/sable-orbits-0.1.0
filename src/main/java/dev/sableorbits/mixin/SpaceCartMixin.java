package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractMinecart.class)
abstract class SpaceCartMixin {
    @Inject(method = "getDragAir", at = @At("HEAD"), cancellable = true)
    private void coastInVacuum(CallbackInfoReturnable<Double> result) {
        if (GravityFields.vacuum((AbstractMinecart) (Object) this)) result.setReturnValue(1.0);
    }
}
