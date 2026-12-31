package lvjia.nadir.mixin;

import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntitySubLevelUtil.class, remap = false)
abstract class PlanetOrientationMixin {
    // SurfaceWalker carries the full rotation. Sable would add world yaw again each frame.
    @Inject(method = "hasCustomEntityOrientation", at = @At("HEAD"), cancellable = true)
    private static void surfaceRotation(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (entity instanceof LocalPlayer player && SurfaceWalker.surface(player) != null) {
            result.setReturnValue(true);
        }
    }
}
