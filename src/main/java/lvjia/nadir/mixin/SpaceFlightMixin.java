package lvjia.nadir.mixin;

import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class SpaceFlightMixin {
    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void followPlanet(CallbackInfo ci) {
        PlanetaryWorld.followFlight((LocalPlayer) (Object) this);
    }

    @Redirect(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;isAlwaysFlying()Z"), require = 2)
    private boolean keepCreativeFlight(MultiPlayerGameMode mode) {
        LocalPlayer player = (LocalPlayer) (Object) this;
        // Retain an existing flight, but never start it here. A delayed ship/room
        // update must not send a new "flying=true" back after the server revoked it.
        return mode.isAlwaysFlying() || player.getAbilities().flying && player.isCreative() && GravityFields.vacuum(player);
    }
}
