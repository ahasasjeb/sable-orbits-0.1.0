package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.client.avatar.PlayerSurfaceGait;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelLoadStatusManager.class)
abstract class PlanetSurfaceReadyMixin {
    @Shadow @Final private LocalPlayer player;

    // Only replaces the local mesh test AFTER the server has sent its readiness packet.
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean realSurfaceReady(boolean ordinary) {
        return ordinary || PlayerSurfaceGait.of(player).hasCompiledSupport(player);
    }
}
