package lvjia.nadir.mixin;

import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sable computes its tracked ray origin directly from world Y and eye height.
 * Apply the same local vertical used by Camera.setup to that interpolated ray. */
@Mixin(value = ActiveSableCompanion.class, remap = false)
abstract class PlanetPickMixin {
    @Inject(method = "getEyePositionInterpolated", at = @At("RETURN"), cancellable = true)
    private void planetEye(Entity entity, float partial, CallbackInfoReturnable<Vec3> result) {
        if (!(entity instanceof Player player)
                || !(Sable.HELPER.getTrackingOrVehicleSubLevel(entity) instanceof ClientSubLevel)) return;
        var offset = SurfaceWalker.eyeOffset(player, partial);
        if (offset != Vec3.ZERO) result.setReturnValue(result.getReturnValue().add(offset));
    }
}
