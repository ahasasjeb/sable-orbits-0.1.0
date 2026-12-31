package lvjia.nadir.mixin;

import lvjia.nadir.client.PlanetSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class PlanetSkyMixin {
    @Shadow private ClientLevel level;

    @ModifyArg(method = "renderSky", index = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Matrix4f;)V"))
    private Matrix4f alignSky(Matrix4f view) {
        return level.effects() instanceof PlanetSky sky ? sky.skyView(view) : view;
    }

    // The equinox-only east/west switch would put sunset in the wrong part
    // of the sky, especially on polar faces and sharply tilted planets.
    @ModifyArg(method = "renderSky", index = 0,
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSunAngle(F)F")),
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V"))
    private Quaternionf solarAzimuth(Quaternionf rotation) {
        return level.effects() instanceof PlanetSky sky && sky.active() ? sky.sunriseRotation() : rotation;
    }

    // Draw after the atmospheric gradient, before vanilla submits its Sun,
    // Moon and star buffers. The global Y horizon is meaningless on a moving cube.
    @Inject(method = "renderSky", cancellable = true, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;blendFuncSeparate(Lcom/mojang/blaze3d/platform/GlStateManager$SourceFactor;Lcom/mojang/blaze3d/platform/GlStateManager$DestFactor;Lcom/mojang/blaze3d/platform/GlStateManager$SourceFactor;Lcom/mojang/blaze3d/platform/GlStateManager$DestFactor;)V"))
    private void drawOrbitingBodies(Matrix4f view, Matrix4f projection, float partial, Camera camera,
                                    boolean foggy, Runnable setupFog, CallbackInfo ci) {
        if (level.effects() instanceof PlanetSky sky) {
            sky.draw(level, partial, camera, view, projection);
            ci.cancel();
        }
    }
}
