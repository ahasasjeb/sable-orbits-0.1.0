package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.world.SurfaceFall;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(LivingEntity.class)
abstract class SurfaceFallEffectsMixin {
    @ModifyArgs(method = "checkFallDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private void landingInScene(Args args) {
        if ((Object) this instanceof ServerPlayer p) {
            var point = SurfaceFall.of(p).impact();
            if (point != null) { args.set(1,point.x); args.set(2,point.y); args.set(3,point.z); }
        }
    }

    @ModifyExpressionValue(method = "playBlockFallSound", at = @At(value = "NEW",
            target = "(III)Lnet/minecraft/core/BlockPos;"))
    private BlockPos soundOfActualSurface(BlockPos vanilla) {
        return (Object) this instanceof ServerPlayer p ? SurfaceFall.of(p).support(vanilla) : vanilla;
    }
}
