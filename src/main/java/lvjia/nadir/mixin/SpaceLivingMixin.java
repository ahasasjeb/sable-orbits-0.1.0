package lvjia.nadir.mixin;

import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class SpaceLivingMixin {
    @ModifyConstant(method = "aiStep", constant = @Constant(doubleValue = 0.003), require = 3)
    private double keepSmallAccelerations(double threshold) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (PlanetaryWorld.inOrbit(entity)) return 0;
        if (PlanetaryWorld.isSurface(entity.level()) && entity.getGravity() < threshold) return 0;
        return threshold;
    }

    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void disableClimbing(CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof Player player && GravityFields.vacuum(player)) result.setReturnValue(false);
    }

    @Inject(method = "maxUpStep", at = @At("HEAD"), cancellable = true)
    private void disableStep(CallbackInfoReturnable<Float> result) {
        if ((Object) this instanceof Player player && GravityFields.vacuum(player)) result.setReturnValue(0f);
    }

    @Inject(method = "shouldDiscardFriction", at = @At("HEAD"), cancellable = true)
    private void noMobDrag(CallbackInfoReturnable<Boolean> result) {
        LivingEntity entity = (LivingEntity) (Object) this;
        if (entity instanceof Player player && player.getAbilities().flying) return;
        if (GravityFields.vacuum(entity)) result.setReturnValue(true);
    }
}
