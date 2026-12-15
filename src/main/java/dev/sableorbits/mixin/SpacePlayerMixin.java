package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class SpacePlayerMixin {
    // Let vanilla travel apply friction and creative flight. Disable the other
    // sources of vertical input without clearing impulses already on the player.
    @Inject(method = {"isAffectedByFluids", "isSwimming", "tryToStartFallFlying"}, at = @At("HEAD"), cancellable = true)
    private void disableVerticalInput(CallbackInfoReturnable<Boolean> result) {
        if (SableOrbits.isSpace(((Player) (Object) this).level())) result.setReturnValue(false);
    }

    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void disableJump(CallbackInfo ci) {
        if (SableOrbits.isSpace(((Player) (Object) this).level())) ci.cancel();
    }
}
