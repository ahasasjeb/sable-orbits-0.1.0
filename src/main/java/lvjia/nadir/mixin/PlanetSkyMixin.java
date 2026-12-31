package lvjia.nadir.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import lvjia.nadir.client.PlanetSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.LevelHeightAccessor;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class PlanetSkyMixin {
    @Shadow private ClientLevel level;

    @Redirect(method = "renderSky", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel$ClientLevelData;getHorizonHeight(Lnet/minecraft/world/level/LevelHeightAccessor;)D"))
    private double orbitalHorizon(ClientLevel.ClientLevelData data, LevelHeightAccessor height) {
        if (level.effects() instanceof PlanetSky sky && sky.orbit()) return Double.NEGATIVE_INFINITY;
        return data.getHorizonHeight(height);
    }

    @ModifyArg(method = {"renderSky", "renderClouds"}, index = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Matrix4f;)V"))
    private Matrix4f alignSky(Matrix4f view) {
        return level.effects() instanceof PlanetSky sky ? sky.skyView(view) : view;
    }

    @ModifyVariable(method = "renderClouds", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double cloudX(double x) {
        return level.effects() instanceof PlanetSky sky ? sky.cloudCoordinate(0, x) : x;
    }

    @ModifyVariable(method = "renderClouds", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double cloudY(double y) {
        return level.effects() instanceof PlanetSky sky ? sky.cloudCoordinate(1, y) : y;
    }

    @ModifyVariable(method = "renderClouds", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double cloudZ(double z) {
        return level.effects() instanceof PlanetSky sky ? sky.cloudCoordinate(2, z) : z;
    }

    @Inject(method = "renderClouds", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V"))
    private void fadeClouds(CallbackInfo ci) {
        if (level.effects() instanceof PlanetSky sky && sky.active()) {
            RenderSystem.setShaderColor(1, 1, 1, sky.clouds());
        }
    }

    @Inject(method = "renderClouds", at = @At("RETURN"))
    private void afterClouds(CallbackInfo ci) {
        if (level.effects() instanceof PlanetSky sky && sky.active()) RenderSystem.setShaderColor(1, 1, 1, 1);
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

    @ModifyArg(method = "renderSky", index = 0,
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getStarBrightness(F)F")),
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V"))
    private Matrix4f inertialStars(Matrix4f view) {
        return level.effects() instanceof PlanetSky sky && sky.active() ? sky.starView() : view;
    }

    // These two sprites share an additive blend and a single rain opacity.
    @ModifyArg(method = "renderSky", index = 3,
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getStarBrightness(F)F")),
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderColor(FFFF)V"))
    private float fadeCelestialSprites(float alpha) {
        return level.effects() instanceof PlanetSky sky && sky.active() ? sky.clouds() * alpha : alpha;
    }

    @Inject(method = "renderSky", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;disableBlend()V"))
    private void drawOrbitingBodies(Matrix4f view, Matrix4f projection, float partial, Camera camera,
                                    boolean foggy, Runnable setupFog, CallbackInfo ci) {
        if (level.effects() instanceof PlanetSky sky && sky.active()) {
            sky.draw(level, partial, camera, projection);
        }
    }
}
