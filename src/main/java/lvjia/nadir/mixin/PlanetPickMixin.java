package lvjia.nadir.mixin;

import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.client.SurfaceCamera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tracked Sable picking supplies its own eye; rotate its actual (unsmoothed) height,
 * just like vanilla, about the same spherical foot as the camera. */
@Mixin(value = ActiveSableCompanion.class, remap = false)
abstract class PlanetPickMixin {
    @Inject(method = "getEyePositionInterpolated", at = @At("HEAD"), cancellable = true)
    private void planetEye(Entity entity, float partial, CallbackInfoReturnable<Vec3> result) {
        if (!(entity instanceof Player player)
                || !(Sable.HELPER.getTrackingOrVehicleSubLevel(entity) instanceof ClientSubLevel)) return;
        var frame = SurfaceCamera.sample(player, partial);
        if (frame != null) result.setReturnValue(frame.eye(player.getEyeHeight()));
    }
}
