package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class SpaceEntityMixin {
    // Leave the serialized NoGravity flag alone so transitions out of space are automatic.
    @Inject(method = "getGravity", at = @At("HEAD"), cancellable = true)
    private void zeroGravity(CallbackInfoReturnable<Double> result) {
        if (SableOrbits.isSpace(((Entity) (Object) this).level())) result.setReturnValue(0.0);
    }
}
