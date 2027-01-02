package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GrowingPlantBlock.class)
abstract class PlanetKelpMixin {
    @ModifyExpressionValue(method="canSurvive",at=@At(value="FIELD",target="Lnet/minecraft/world/level/block/GrowingPlantBlock;growthDirection:Lnet/minecraft/core/Direction;"))
    private Direction rootDirection(Direction original,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(original);
    }
    @ModifyExpressionValue(method = "getStateForPlacement(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/block/GrowingPlantBlock;growthDirection:Lnet/minecraft/core/Direction;"))
    private Direction placeKelp(Direction original, @Local(argsOnly = true) BlockPlaceContext context) {
        return SurfaceFrame.at(context.getLevel(),context.getClickedPos()).toPlot(original);
    }
}

@Mixin(GrowingPlantHeadBlock.class)
abstract class PlanetKelpHeadMixin {
    @ModifyExpressionValue(method = {"randomTick", "performBonemeal"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/GrowingPlantHeadBlock;growthDirection:Lnet/minecraft/core/Direction;"))
    private Direction growKelp(Direction original, @Local(argsOnly = true) ServerLevel level,
                               @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level,pos).toPlot(original);
    }
}

@Mixin(GrowingPlantBodyBlock.class)
abstract class PlanetKelpBodyMixin {
    @ModifyExpressionValue(method = "getHeadPos", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/GrowingPlantBodyBlock;growthDirection:Lnet/minecraft/core/Direction;"))
    private Direction findTip(Direction original, @Local(argsOnly = true) BlockGetter level,
                              @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level,pos).toPlot(original);
    }
}

@Mixin({GrowingPlantHeadBlock.class, GrowingPlantBodyBlock.class})
abstract class PlanetKelpMealMixin {
    @ModifyArg(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"))
    private Direction checkTip(Direction original, @Local(argsOnly = true) LevelReader level,
                               @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level,pos).toPlot(original);
    }
}
