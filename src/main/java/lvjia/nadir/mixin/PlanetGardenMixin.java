package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin({HangingRootsBlock.class, SporeBlossomBlock.class, MangrovePropaguleBlock.class})
abstract class PlanetHangingMixin {
    @Redirect(method = "canSurvive", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos canSurviveUp(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }

    @ModifyExpressionValue(method = "canSurvive", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction canSurviveDownfield(Direction dir, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).down;
    }

    @ModifyExpressionValue(method = "updateShape", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction updateShapeUpfield(Direction dir, @Local(argsOnly = true) LevelAccessor level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).up;
    }
}

@Mixin({WaterlilyBlock.class, SmallDripleafBlock.class})
abstract class PlanetWaterSurfaceMixin {
    @Redirect(method = "mayPlaceOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos mayPlaceOnUp(BlockPos p, @Local(argsOnly = true) BlockGetter level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }
}

@Mixin({net.minecraft.world.item.PlaceOnWaterBlockItem.class})
abstract class PlanetLilyItemMixin {
    @Redirect(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos useUp(BlockPos p, @Local(argsOnly = true) Level level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }
}

@Mixin({MangroveLeavesBlock.class})
abstract class PlanetPropaguleMixin {
    @Redirect(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos isValidBonemealTargetDown(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos performBonemealDown(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }
}

@Mixin({AzaleaBlock.class})
abstract class PlanetAzaleaMixin {
    @Redirect(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos isValidBonemealTargetUp(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }
}

@Mixin({SaplingBlock.class, SweetBerryBushBlock.class})
abstract class PlanetGardenLightMixin {
    @Redirect(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos randomTickUp(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }
}

@Mixin({PitcherCropBlock.class})
abstract class PlanetPitcherMixin {
    @Redirect(method = "canGrow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos canGrowUp(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }

    @Redirect(method = "grow", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos growUp(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }

    @Redirect(method = "getLowerHalf", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos getLowerHalfDown(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }
}

@Mixin({FungusBlock.class})
abstract class PlanetFungusSoilMixin {
    @Redirect(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos isValidBonemealTargetDown(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }
}

@Mixin({StemBlock.class})
abstract class PlanetFruitMixin {
    @Redirect(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos randomTickDown(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }

    @ModifyArg(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"), index = 0)
    private Direction randomTickDirection(Direction dir, @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(dir);
    }
}

@Mixin({CocoaBlock.class})
abstract class PlanetCocoaMixin {
    @ModifyArg(method = "canSurvive", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"), index = 0)
    private Direction canSurviveDirection(Direction dir, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(dir);
    }

    @ModifyArg(method = "canSurvive", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;canSustainPlant(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/neoforged/neoforge/common/util/TriState;"), index = 2)
    private Direction canSurviveSoilarg(Direction dir, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(dir);
    }
}

@Mixin({SeaPickleBlock.class})
abstract class PlanetPickleMixin {
    @ModifyExpressionValue(method = "mayPlaceOn", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction mayPlaceOnUpfield(Direction dir, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).up;
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos performBonemealDown(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }
}

@Mixin({SmallDripleafBlock.class})
abstract class PlanetSmallDripleafMixin {
    @Redirect(method = "setPlacedBy", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos setPlacedByUp(BlockPos p, @Local(argsOnly = true) Level level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos performBonemealUp(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).up);
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos performBonemealDown(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level,p).down);
    }
}
