package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.client.PlanetSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
abstract class PlanetExposureMixin {
    @ModifyExpressionValue(method = {"getSkyColor", "getSkyDarken", "getCloudColor"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float localVisualRain(float raw) { return PlanetSky.visualRain((ClientLevel)(Object)this, raw); }

    @ModifyExpressionValue(method = {"getSkyColor", "getSkyDarken", "getCloudColor"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getThunderLevel(F)F"))
    private float localVisualThunder(float raw) { return PlanetSky.visualThunder((ClientLevel)(Object)this, raw); }

    @Inject(method = "getStarBrightness", at = @At("RETURN"), cancellable = true)
    private void stellarExtinction(float partial, CallbackInfoReturnable<Float> result) {
        if (((ClientLevel) (Object) this).effects() instanceof PlanetSky sky && sky.active()) {
            result.setReturnValue(result.getReturnValueF() * sky.transmission());
        }
    }

    @Inject(method = "getSkyDarken", at = @At("RETURN"), cancellable = true)
    private void solarIrradiance(float partial, CallbackInfoReturnable<Float> result) {
        if (((ClientLevel) (Object) this).effects() instanceof PlanetSky sky && sky.active()) {
            // Keep vanilla's night floor so only sunlight attenuates with distance.
            result.setReturnValue(0.2f + (result.getReturnValueF() - 0.2f) * sky.exposure());
        }
    }

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void atmosphericLight(CallbackInfoReturnable<Vec3> result) {
        if (((ClientLevel) (Object) this).effects() instanceof PlanetSky sky && sky.active()) {
            result.setReturnValue(sky.atmosphere(result.getReturnValue()));
        }
    }
}
