package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class PlanetStormTickMixin {
    // A global +Y heightmap is not a surface on a rotating planet. Do not put ordinary
    // snow/ice, water in cauldrons, fire, skeleton traps or a bolt on the wrong face.
    @Inject(method = "tickPrecipitation", at = @At("HEAD"), cancellable = true)
    private void skipVerticalDeposition(BlockPos pos, CallbackInfo ci) {
        if (PlanetaryWorld.isSurface((ServerLevel)(Object)this)) ci.cancel();
    }

    @Redirect(method = "tickChunk", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isThundering()Z"))
    private boolean skipVerticalBolt(ServerLevel level) {
        return !PlanetaryWorld.isSurface(level) && level.isThundering();
    }
}
