package lvjia.nadir.mixin;

import lvjia.nadir.client.PlanetSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.LevelTimeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelTimeAccess.class)
interface PlanetTimeMixin {
    @Inject(method = "getTimeOfDay", at = @At("HEAD"), cancellable = true)
    private void localSunAngle(float partial, CallbackInfoReturnable<Float> result) {
        if ((Object) this instanceof ClientLevel level && level.effects() instanceof PlanetSky sky && sky.active()) {
            result.setReturnValue(sky.timeOfDay());
        }
    }
}
