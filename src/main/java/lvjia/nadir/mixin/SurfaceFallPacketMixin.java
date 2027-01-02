package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lvjia.nadir.world.SurfaceFall;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only the already-accepted movement branch. Packet validation and rejected moves stay vanilla. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class SurfaceFallPacketMixin {
    @WrapOperation(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/level/ServerPlayer;doCheckFallDamage(DDDZ)V"))
    private void acceptedStep(ServerPlayer player, double dx, double dy, double dz, boolean ground,
                              Operation<Void> original) {
        var fall = SurfaceFall.of(player);
        fall.begin(player, dx, dy, dz, ground);
        try {
            original.call(player, dx, dy, dz, ground);
            fall.afterLandingCheck(player);
        } finally {
            fall.end();
        }
    }

    @WrapWithCondition(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;resetFallDistance()V"))
    private boolean onlyVanillaWorldUp(ServerPlayer player) {
        // Local upward motion already resets the distance after the accepted landing check. Do not also reset
        // on positive world Y: on a bottom face that can be a fall, not an ascent.
        return !SurfaceFall.of(player).usesLocalAxis();
    }
}
