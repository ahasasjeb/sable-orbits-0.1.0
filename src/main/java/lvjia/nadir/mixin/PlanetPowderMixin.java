package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.ConcretePowderBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Water underneath powder reacts when the grain enters it, not while still hanging above it. */
@Mixin(ConcretePowderBlock.class)
abstract class PlanetPowderMixin {
    @ModifyExpressionValue(method = "touchesLiquid", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private static Direction belowGrain(Direction vanilla, @Local(argsOnly = true) BlockGetter level,
                                        @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).down;
    }
}
