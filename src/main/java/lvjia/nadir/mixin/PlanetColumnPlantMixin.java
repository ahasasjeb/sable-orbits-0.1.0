package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin({CactusBlock.class, SugarCaneBlock.class, BambooSaplingBlock.class, BambooStalkBlock.class})
abstract class PlanetColumnGrowMixin {
    @Redirect(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos growOutward(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level, p).up);
    }
}

@Mixin({CactusBlock.class, SugarCaneBlock.class})
abstract class PlanetColumnPlantMixin {
    @Redirect(method = "randomTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos columnHeight(BlockPos p, int height, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level, p).down, height);
    }

    @Redirect(method = "canSurvive", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos alongSoil(BlockPos p, Direction local, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true) BlockPos origin) {
        return p.relative(SurfaceFrame.at(level, origin).toPlot(local));
    }
}

@Mixin({BambooSaplingBlock.class, BambooStalkBlock.class})
abstract class PlanetBambooMixin {
    @ModifyExpressionValue(method = "updateShape", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction upperChange(Direction original, @Local(argsOnly = true) LevelAccessor level, @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        return SurfaceFrame.at(level, pos).up;
    }

    @Redirect(method = "growBamboo", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos tip(BlockPos p, @Local(argsOnly = true) Level level) {
        return p.relative(SurfaceFrame.at(level, p).up);
    }
}

@Mixin({BambooSaplingBlock.class})
abstract class PlanetBambooSaplingMixin {
    @Redirect(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos hasSpace(BlockPos p, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level, p).up);
    }
}

@Mixin({BambooStalkBlock.class})
abstract class PlanetBambooColumnMixin {
    @Redirect(method = "getStateForPlacement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos root(BlockPos p, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(), p).down);
    }

    @Redirect(method = "getStateForPlacement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos tip(BlockPos p, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(), p).up);
    }

    @ModifyExpressionValue(method = "getStateForPlacement", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction supportFace(Direction original, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return SurfaceFrame.at(ctx.getLevel(), ctx.getClickedPos()).up;
    }

    @Redirect(method = "growBamboo", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos previous(BlockPos p, @Local(argsOnly = true) Level level) {
        return p.relative(SurfaceFrame.at(level, p).down);
    }

    @Redirect(method = "growBamboo", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos previousLayers(BlockPos p, int height, @Local(argsOnly = true) Level level) {
        return p.relative(SurfaceFrame.at(level, p).down, height);
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos top(BlockPos p, int height, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level, p).up, height);
    }

    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos next(BlockPos p, @Local(argsOnly = true) ServerLevel level) {
        return p.relative(SurfaceFrame.at(level, p).up);
    }

    @Redirect(method = "isValidBonemealTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos currentTop(BlockPos p, int height, @Local(argsOnly = true) LevelReader level) {
        return p.relative(SurfaceFrame.at(level, p).up, height);
    }

    @Redirect(method = "getHeightAboveUpToMax", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos above(BlockPos p, int height, @Local(argsOnly = true) BlockGetter level) {
        return p.relative(SurfaceFrame.at(level, p).up, height);
    }

    @Redirect(method = "getHeightBelowUpToMax", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below(I)Lnet/minecraft/core/BlockPos;"))
    private BlockPos below(BlockPos p, int height, @Local(argsOnly = true) BlockGetter level) {
        return p.relative(SurfaceFrame.at(level, p).down, height);
    }
}
