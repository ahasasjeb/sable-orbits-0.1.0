package lvjia.nadir.mixin;

import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class PlanetCameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow public abstract Vec3 getPosition();

    @Inject(method = "setup", at = @At("TAIL"))
    private void surfaceEye(BlockGetter level, Entity entity, boolean detached, boolean reverse,
                            float partial, CallbackInfo ci) {
        if (!(entity instanceof Player player)) return;
        var offset = SurfaceWalker.eyeOffset(player, partial);
        if (offset != Vec3.ZERO) setPosition(getPosition().add(offset));
    }
}
