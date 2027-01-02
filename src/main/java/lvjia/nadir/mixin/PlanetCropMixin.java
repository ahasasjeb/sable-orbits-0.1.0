package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin({CropBlock.class})
abstract class PlanetCropMixin {
    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos root(BlockPos p, @Local(argsOnly = true) BlockGetter level) {
        return p.relative(SurfaceFrame.at(level, p).down);
    }

    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private static BlockPos soil(BlockPos p, int x, int y, int z, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos origin) {
        return SurfaceFrame.at(level, origin).offset(p, x, y, z);
    }

    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;west()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos west(BlockPos p, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos origin) {
        return p.relative(SurfaceFrame.at(level, origin).east.getOpposite());
    }

    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;east()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos east(BlockPos p, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos origin) {
        return p.relative(SurfaceFrame.at(level, origin).east);
    }

    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;north()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos north(BlockPos p, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos origin) {
        return p.relative(SurfaceFrame.at(level, origin).south.getOpposite());
    }

    @Redirect(method = "getGrowthSpeed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;south()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos south(BlockPos p, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos origin) {
        return p.relative(SurfaceFrame.at(level, origin).south);
    }

    @ModifyExpressionValue(method = "getGrowthSpeed", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private static Direction soilFace(Direction original, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        return SurfaceFrame.at(level, pos).up;
    }
}

@Mixin({ShovelItem.class})
abstract class PlanetPathToolMixin {
    @Redirect(method = "useOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos ceiling(BlockPos p, @Local(argsOnly = true) UseOnContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(), p).up);
    }

    @ModifyExpressionValue(method = "useOn", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction floor(Direction original, @Local(argsOnly = true) UseOnContext ctx) {
        return SurfaceFrame.at(ctx.getLevel(), ctx.getClickedPos()).down;
    }
}

@Mixin({IBlockExtension.class})
interface PlanetHoeMixin {
    @Redirect(method = "getToolModifiedState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos aboveTilledBlock(BlockPos p, @Local(argsOnly = true) UseOnContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(), p).up);
    }
}
