package lvjia.nadir.mixin;

import lvjia.nadir.gravity.GravityFields;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import lvjia.nadir.world.SurfaceWalker;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class SpaceEntityMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void turnOnSurface(double x, double y, CallbackInfo ci) {
        if ((Object) this instanceof Player player && SurfaceWalker.turn(player, x, y)) ci.cancel();
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void surfaceEye(CallbackInfoReturnable<Vec3> result) {
        interpolatedSurfaceEye(1, result);
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void interpolatedSurfaceEye(float partial, CallbackInfoReturnable<Vec3> result) {
        if ((Object) this instanceof Player player) {
            var offset = SurfaceWalker.eyeOffset(player, partial);
            if (offset != Vec3.ZERO) result.setReturnValue(result.getReturnValue().add(offset));
        }
    }

    // Leave the serialized NoGravity flag alone so transitions out of space are automatic.
    @Inject(method = "getGravity", at = @At("RETURN"), cancellable = true)
    private void adjustGravity(CallbackInfoReturnable<Double> result) {
        double vanilla = result.getReturnValueD();
        double adjusted = GravityFields.apply((Entity) (Object) this, vanilla);
        if (adjusted != vanilla) result.setReturnValue(adjusted);
    }
}
