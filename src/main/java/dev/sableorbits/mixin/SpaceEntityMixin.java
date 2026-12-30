package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class SpaceEntityMixin {
    // Leave the serialized NoGravity flag alone so transitions out of space are automatic.
    @Inject(method = "getGravity", at = @At("RETURN"), cancellable = true)
    private void adjustGravity(CallbackInfoReturnable<Double> result) {
        double vanilla = result.getReturnValueD();
        double adjusted = GravityFields.apply((Entity) (Object) this, vanilla);
        if (adjusted != vanilla) result.setReturnValue(adjusted);
    }
}
