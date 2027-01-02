package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfacePlacement;
import lvjia.nadir.world.rail.RailChart;
import lvjia.nadir.world.rail.PlanetCartScope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BaseRailBlock.class)
abstract class PlanetRailBlockMixin {
    @ModifyExpressionValue(method = "getStateForPlacement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/context/BlockPlaceContext;getHorizontalDirection()Lnet/minecraft/core/Direction;"))
    private Direction heading(Direction vanilla, @Local(argsOnly = true) BlockPlaceContext ctx) {
        if (!PlanetCartScope.stockRail(((BaseRailBlock)(Object)this).defaultBlockState())) return vanilla;
        return SurfacePlacement.horizontalOnPlot(ctx, vanilla, PlanetAtlas.frame(ctx.getLevel(), ctx.getClickedPos()));
    }

    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
    private void canPlace(BlockState state, LevelReader level, BlockPos p, CallbackInfoReturnable<Boolean> out) {
        if (!PlanetCartScope.stockRail(state)) return;
        var f = SurfaceFrame.at(level, p);
        if (f != SurfaceFrame.TOP) out.setReturnValue(RailChart.rigid(level, p.relative(f.down), f));
    }

    @Inject(method = "shouldBeRemoved", at = @At("HEAD"), cancellable = true)
    private static void support(BlockPos p, Level level, RailShape shape, CallbackInfoReturnable<Boolean> out) {
        if (!PlanetCartScope.stockRail(level.getBlockState(p))) return;
        var f = SurfaceFrame.at(level, p);
        if (f == SurfaceFrame.TOP) return;
        Direction rise = switch (shape) {
            case ASCENDING_EAST -> Direction.EAST;
            case ASCENDING_WEST -> Direction.WEST;
            case ASCENDING_NORTH -> Direction.NORTH;
            case ASCENDING_SOUTH -> Direction.SOUTH;
            default -> null;
        };
        out.setReturnValue(!RailChart.rigid(level, p.relative(f.down), f)
                || rise != null && !RailChart.rigid(level, p.relative(f.toPlot(rise)), f));
    }

    @ModifyExpressionValue(method = "onRemove", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;")})
    private BlockPos notifySupport(BlockPos vanilla, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos p,
                                  @Local(argsOnly = true, ordinal = 0) BlockState state) {
        return PlanetCartScope.stockRail(state) ? RailChart.at(level, p).fold(p, vanilla) : vanilla;
    }
}
