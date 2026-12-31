package lvjia.nadir.mixin;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.level.material.WaterFluid;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FluidInteractionRegistry.class, remap = false)
abstract class PlanetFluidContactMixin {
    // NeoForge treats the falling lava/water contact separately from the other five.
    @ModifyExpressionValue(method = "canInteract", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/LiquidBlock;POSSIBLE_FLOW_DIRECTIONS:Lcom/google/common/collect/ImmutableList;"))
    private static ImmutableList<Direction> contacts(ImmutableList<Direction> original,
                                                      @Local(argsOnly = true) Level level,
                                                      @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).flowDirections;
    }
}

@Mixin(WaterFluid.class)
abstract class PlanetWaterContactMixin {
    @ModifyExpressionValue(method = "canBeReplacedWith", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction incomingLava(Direction original, @Local(argsOnly = true) BlockGetter level,
                                   @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).down;
    }
}

@Mixin(LavaFluid.class)
abstract class PlanetLavaMixin {
    @ModifyExpressionValue(method = "spreadTo", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction fallingLava(Direction original, @Local(argsOnly = true) LevelAccessor level,
                                  @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).down;
    }
}
