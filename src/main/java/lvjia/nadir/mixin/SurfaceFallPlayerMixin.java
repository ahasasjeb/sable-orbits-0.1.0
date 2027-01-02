package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.world.SurfaceFall;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(ServerPlayer.class)
abstract class SurfaceFallPlayerMixin implements SurfaceFall.Holder {
    @Unique private final SurfaceFall nadir$fall = new SurfaceFall();
    @Override public SurfaceFall nadir$surfaceFall() { return nadir$fall; }

    @ModifyArg(method = "doCheckFallDamage", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V"))
    private double localDescent(double worldY) { return nadir$fall.vertical(worldY); }

    @ModifyExpressionValue(method = "doCheckFallDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;getOnPosLegacy()Lnet/minecraft/core/BlockPos;"))
    private BlockPos actualSupport(BlockPos original) { return nadir$fall.support(original); }

    @ModifyArgs(method = "doCheckFallDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private void extraLandingEffects(Args args) {
        var point = nadir$fall.impact();
        if (point != null) { args.set(1,point.x); args.set(2,point.y); args.set(3,point.z); }
    }
}
