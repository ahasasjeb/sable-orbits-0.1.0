package lvjia.nadir.mixin;

import lvjia.nadir.gravity.GravityFields;
import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.rail.PlanetCartTrack;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractMinecart.class)
abstract class SpaceCartMixin {
    @Inject(method = "getDragAir", at = @At("HEAD"), cancellable = true)
    private void coastInVacuum(CallbackInfoReturnable<Double> result) {
        var cart = (AbstractMinecart) (Object) this;
        // A retained cart's plot coordinates are not a position in deep space.
        if (PlanetCartTrack.frame(cart) != null) {
            var body = Sable.HELPER.getContaining(cart);
            var p = body.logicalPose().transformPosition(cart.position());
            if (PlanetAtlas.near(cart.level(), p.x, p.y, p.z) != null) return;
        }
        if (GravityFields.vacuum(cart)) result.setReturnValue(1.0);
    }
}
