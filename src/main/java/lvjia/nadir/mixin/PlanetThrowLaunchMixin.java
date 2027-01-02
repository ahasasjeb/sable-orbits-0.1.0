package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.motion.SurfaceThrows;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class PlanetThrowLaunchMixin {
    @Inject(method="shootFromRotation", at=@At("HEAD"), cancellable=true)
    private void nadir$localThrow(Entity source, float pitch, float yaw, float loft, float speed,
                                  float spread, CallbackInfo ci) {
        if ((Object)this instanceof ThrowableProjectile shot && source instanceof Player p
                && PlanetaryWorld.isSurface(p.level()) && SurfaceThrows.launch(shot,p,pitch,yaw,loft,speed,spread))
            ci.cancel();
    }
}
