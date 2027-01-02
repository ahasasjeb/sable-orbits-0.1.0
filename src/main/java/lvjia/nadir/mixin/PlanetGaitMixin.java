package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lvjia.nadir.client.avatar.PlayerSurfaceGait;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractClientPlayer.class)
abstract class PlanetGaitMixin implements PlayerSurfaceGait.Access {
    @Unique private final PlayerSurfaceGait nadir$gait = new PlayerSurfaceGait();
    @Override public PlayerSurfaceGait nadir$gait() { return nadir$gait; }
}

@Mixin(Player.class)
abstract class PlanetLocalGaitMixin {
    // Custom travel uses setPos, not Entity.move or LivingEntity.travel. Fill their
    // missing gait bookkeeping before Player.aiStep interpolates the vanilla hand bob.
    @Inject(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;aiStep()V", shift = At.Shift.AFTER))
    private void surfaceStep(CallbackInfo ci) {
        if ((Object)this instanceof LocalPlayer p) PlayerSurfaceGait.of(p).tick(p);
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;horizontalDistance()D"))
    private double surfaceSpeed(double vanilla) {
        return (Object)this instanceof LocalPlayer p ? PlayerSurfaceGait.of(p).bobSpeed(p, vanilla) : vanilla;
    }
}

@Mixin(RemotePlayer.class)
abstract class PlanetRemoteGaitMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/RemotePlayer;calculateEntityAnimation(Z)V"))
    private void surfaceStep(RemotePlayer p, boolean airborne, Operation<Void> vanilla) {
        var gait = PlayerSurfaceGait.of(p);
        if (!gait.tick(p)) {
            vanilla.call(p, airborne);
            return;
        }
        float target = p.onGround() && !p.isDeadOrDying() ? Math.min(.1F, (float)gait.bobSpeed(p, 0)) : 0;
        p.bob = p.oBob + (target - p.oBob) * .4F;
    }
}
