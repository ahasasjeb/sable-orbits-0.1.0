package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.client.PlanetSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** FogRenderer applies Overworld rain again after receiving the sky's fog colour. */
@Mixin(FogRenderer.class)
abstract class PlanetFogWeatherMixin {
    @ModifyExpressionValue(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private static float localRain(float raw, Camera camera, float partial, ClientLevel level) {
        return PlanetSky.visualRain(level, raw);
    }

    @ModifyExpressionValue(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getThunderLevel(F)F"))
    private static float localThunder(float raw, Camera camera, float partial, ClientLevel level) {
        return PlanetSky.visualThunder(level, raw);
    }
}
