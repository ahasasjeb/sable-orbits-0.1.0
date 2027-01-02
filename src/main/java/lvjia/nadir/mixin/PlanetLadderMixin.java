package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfacePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The four stored ladder facings are local wall normals, not global compass directions. */
@Mixin(LadderBlock.class)
abstract class PlanetLadderMixin {
    @ModifyExpressionValue(method = "getStateForPlacement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/context/BlockPlaceContext;getNearestLookingDirections()[Lnet/minecraft/core/Direction;"))
    private Direction[] aiming(Direction[] plot, @Local(argsOnly = true) BlockPlaceContext context) {
        return (Object)this == Blocks.LADDER ? SurfacePlacement.localDirections(context, plot) : plot;
    }

    // The first read addresses the actual neighbouring block. Only the second
    // compares its stored facing, which belongs to that neighbour's own chart.
    @ModifyExpressionValue(method = "getStateForPlacement", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/item/context/BlockPlaceContext;getClickedFace()Lnet/minecraft/core/Direction;"))
    private Direction existingFacing(Direction face, @Local(argsOnly = true) BlockPlaceContext context) {
        if ((Object)this != Blocks.LADDER) return face;
        var clicked = context.getClickedPos().relative(face.getOpposite());
        return SurfaceFrame.at(context.getLevel(), clicked).toLocal(face);
    }

    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
    private void support(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (!state.is(Blocks.LADDER)) return;
        var frame = SurfaceFrame.at(level, pos);
        if (frame == SurfaceFrame.TOP) return;
        var normal = frame.toPlot(state.getValue(LadderBlock.FACING));
        var neighbour = pos.relative(normal.getOpposite());
        result.setReturnValue(level.getBlockState(neighbour).isFaceSturdy(level, neighbour, normal));
    }

    @ModifyExpressionValue(method = "updateShape", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Direction;getOpposite()Lnet/minecraft/core/Direction;"))
    private Direction supportChange(Direction opposite, @Local(argsOnly = true) LevelAccessor level,
                                    @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        return (Object)this == Blocks.LADDER ? SurfaceFrame.at(level, pos).toLocal(opposite) : opposite;
    }
}
