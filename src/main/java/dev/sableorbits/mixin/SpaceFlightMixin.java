package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LocalPlayer.class)
abstract class SpaceFlightMixin {
    @Redirect(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;isAlwaysFlying()Z"), require = 2)
    private boolean keepCreativeFlight(MultiPlayerGameMode mode) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        return mode.isAlwaysFlying() || player.isCreative() && GravityFields.vacuum(player);
    }
}
