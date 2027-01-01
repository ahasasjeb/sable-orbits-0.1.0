package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.weather.PlanetWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class PlanetRainMixin {
    @Inject(method = "isRainingAt", at = @At("HEAD"), cancellable = true)
    private void waterRainOnRotatingFaces(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        Level level = (Level)(Object)this;
        if (PlanetaryWorld.isSurface(level)) result.setReturnValue(PlanetWeather.isWaterRainAt(level, pos));
    }
}
