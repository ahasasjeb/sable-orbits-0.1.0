package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class SpaceLivingMixin {
    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void disableClimbing(CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof Player player && SableOrbits.isSpace(player.level())) result.setReturnValue(false);
    }

    @Inject(method = "maxUpStep", at = @At("HEAD"), cancellable = true)
    private void disableStep(CallbackInfoReturnable<Float> result) {
        if ((Object) this instanceof Player player && SableOrbits.isSpace(player.level())) result.setReturnValue(0f);
    }

    @Inject(method = "shouldDiscardFriction", at = @At("HEAD"), cancellable = true)
    private void noMobDrag(CallbackInfoReturnable<Boolean> result) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (!(entity instanceof Player) && SableOrbits.isSpace(entity.level())) result.setReturnValue(true);
    }
}
