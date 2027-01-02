package lvjia.nadir.mixin;

import lvjia.nadir.client.SurfaceCamera;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class PlanetCameraMixin implements SurfaceCamera.Source {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow private float eyeHeightOld;
    @Shadow private float eyeHeight;
    @Unique private SurfaceCamera nadir$frame;

    @Override public SurfaceCamera nadir$cameraFrame() { return nadir$frame; }

    @Inject(method = "setup", at = @At("HEAD"))
    private void sampleSurface(BlockGetter level, Entity entity, boolean detached, boolean reverse,
                               float partial, CallbackInfo ci) {
        nadir$frame = entity instanceof Player player ? SurfaceCamera.sample(player, partial) : null;
    }

    // Fix the pivot before vanilla/Sable cast their eight boom rays. Moving an already
    // clipped camera at TAIL lets the real eye look through a wall or pull in on empty air.
    @Inject(method = "setup", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void surfaceEye(BlockGetter level, Entity entity, boolean detached, boolean reverse,
                            float partial, CallbackInfo ci) {
        if (nadir$frame != null) setPosition(nadir$frame.eye(Mth.lerp(partial, eyeHeightOld, eyeHeight)));
    }
}
