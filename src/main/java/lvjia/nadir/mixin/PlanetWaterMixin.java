package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FlowingFluid.class)
abstract class PlanetWaterMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void retainOceans(Level level, BlockPos pos, FluidState state, CallbackInfo ci) {
        var face = PlanetAtlas.earthFace(level, pos);
        if (face != null && face != Direction.UP) ci.cancel();
    }
}
