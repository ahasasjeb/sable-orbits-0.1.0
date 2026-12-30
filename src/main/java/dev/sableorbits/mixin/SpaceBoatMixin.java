package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Boat.class)
abstract class SpaceBoatMixin {
    @Inject(method = "floatBoat", at = @At("HEAD"), cancellable = true)
    private void coastInVacuum(CallbackInfo ci) {
        Boat boat = (Boat) (Object) this;
        if (GravityFields.vacuum(boat) && !boat.isInWater() && !boat.onGround()) ci.cancel();
    }
}
