package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.client.SurfaceProjectileVisibility;
import lvjia.nadir.client.avatar.SurfaceAvatar;
import lvjia.nadir.client.avatar.PlayerSurfaceGait;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class PlanetAvatarMixin {
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean includeVisibleSurfaceEntity(boolean ordinary, @Local Entity entity) {
        // LevelRenderer has already accepted the entity's real distance/frustum.
        // Only replace the local terrain-readiness decision, not its depth-tested draw.
        return ordinary || entity instanceof AbstractClientPlayer p && PlayerSurfaceGait.of(p).hasCompiledSupport(p)
                || SurfaceProjectileVisibility.hasCompiledSupport(entity);
    }

    @WrapMethod(method = "renderEntity")
    private void worldAvatar(Entity e, double x, double y, double z, float partial, PoseStack stack,
                             MultiBufferSource buffers, Operation<Void> draw) {
        var previous = SurfaceAvatar.swap(e instanceof AbstractClientPlayer p ? SurfaceAvatar.frame(p, partial) : null);
        try {
            draw.call(e, x, y, z, partial, stack, buffers);
        } finally {
            SurfaceAvatar.swap(previous);
        }
    }
}

@Mixin(LivingEntityRenderer.class)
abstract class PlanetAvatarPoseMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = RENDER, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER))
    private void alignToSurface(LivingEntity e, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        var p = SurfaceAvatar.forEntity(e);
        if (p != null) p.apply(stack);
    }

    // Locals only: never temporarily rotate the entity (network, picking and other renders
    // must see the real orientation). All equipment layers use the same corrected head angles.
    @ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F", ordinal = 0))
    private float bodyHeading(float yaw, @Local(argsOnly = true) LivingEntity e) {
        return SurfaceAvatar.forEntity(e) == null ? yaw : 0;
    }

    @ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;rotLerp(FFF)F", ordinal = 1))
    private float headHeading(float yaw, @Local(argsOnly = true) LivingEntity e) {
        var p = SurfaceAvatar.forEntity(e);
        return p == null ? yaw : p.headYaw();
    }

    @ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F"))
    private float headElevation(float pitch, @Local(argsOnly = true) LivingEntity e) {
        var p = SurfaceAvatar.forEntity(e);
        return p == null ? pitch : p.headPitch();
    }
}

/** Rotate the *anchor*, not the text: names remain readable from every viewer's camera. */
@Mixin(EntityRenderer.class)
abstract class PlanetNameplateMixin {
    @WrapOperation(method = "renderNameTag", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"))
    private void surfaceName(PoseStack stack, double x, double y, double z, Operation<Void> move,
                             @Local(argsOnly = true) Entity entity) {
        var pose = entity instanceof AbstractClientPlayer p ? SurfaceAvatar.forEntity(p) : null;
        if (pose == null) {
            move.call(stack, x, y, z);
        } else {
            var anchor = pose.offset(x, y, z).add(pose.shift());
            move.call(stack, anchor.x, anchor.y, anchor.z);
        }
    }
}

@Mixin(PlayerRenderer.class)
abstract class PlanetScoreLabelMixin {
    @WrapOperation(method = "renderNameTag(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void surfaceScoreSpacing(PoseStack stack, float x, float y, float z, Operation<Void> move,
                                     @Local(argsOnly = true) AbstractClientPlayer p) {
        var pose = SurfaceAvatar.forEntity(p);
        if (pose == null) {
            move.call(stack, x, y, z);
        } else {
            var row = pose.offset(x, y, z);
            move.call(stack, (float) row.x, (float) row.y, (float) row.z);
        }
    }
}
