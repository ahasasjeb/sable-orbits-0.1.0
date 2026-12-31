package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.FluidView;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Iterator;

@Mixin(FlowingFluid.class)
abstract class PlanetWaterMixin {
    @Shadow protected abstract boolean canPassThroughWall(Direction direction, BlockGetter level, BlockPos from,
                                                          BlockState source, BlockPos to, BlockState target);
    @Shadow protected abstract boolean canHoldFluid(BlockGetter level, BlockPos pos, BlockState state, Fluid fluid);

    @WrapMethod(method = "getFlow")
    private Vec3 surfaceFlow(BlockGetter reader, BlockPos pos, FluidState state, Operation<Vec3> original) {
        if (reader instanceof Level level) {
            var frame = SurfaceFrame.at(level, pos);
            if (frame != SurfaceFrame.TOP) {
                var view = new FluidView(level, pos, frame);
                return view.rotate(original.call(view, pos, state));
            }
        }
        return original.call(reader, pos, state);
    }

    @Redirect(method = "hasSameAbove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos heightAbove(BlockPos pos, @Local(argsOnly = true) BlockGetter level) {
        return pos.relative(SurfaceFrame.at(level, pos).up);
    }

    // Sable checks for a floor along plot -Y before allowing a spread. Planets
    // supply their own gravity, so use the ordinary fluid and collision checks.
    @WrapMethod(method = "canSpreadTo")
    private boolean planetSpread(BlockGetter reader, BlockPos from, BlockState source, Direction direction,
                                 BlockPos to, BlockState target, FluidState existing, Fluid fluid,
                                 Operation<Boolean> original) {
        if (!(reader instanceof Level level) || PlanetAtlas.frame(level, from) == null) {
            return original.call(reader, from, source, direction, to, target, existing, fluid);
        }
        return fluid != Fluids.EMPTY && existing.canBeReplacedWith(reader, to, fluid, direction)
                && canPassThroughWall(direction, reader, from, source, to, target)
                && canHoldFluid(reader, to, target, fluid);
    }

    // On a ridge, stepping down the tie-breaking axis lands on the other
    // face at the same radius. It can feed this cell from either side.
    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Direction$Plane;iterator()Ljava/util/Iterator;"))
    private Iterator<Direction> inflow(Direction.Plane plane, @Local(argsOnly = true) Level level,
                                      @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.inflow(level, pos).iterator();
    }

    @ModifyReturnValue(method = "isWaterHole", at = @At("RETURN"))
    private boolean downhill(boolean hole, @Local(argsOnly = true) BlockGetter level,
                             @Local(argsOnly = true, ordinal = 0) BlockPos pos,
                             @Local(argsOnly = true, ordinal = 1) BlockPos below) {
        return hole && SurfaceFrame.at(level, pos) == SurfaceFrame.at(level, below);
    }

    @Redirect(method = "getSpread", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Direction$Plane;iterator()Ljava/util/Iterator;"))
    private Iterator<Direction> sides(Direction.Plane plane, @Local(argsOnly = true) Level level,
                                     @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).sides.iterator();
    }

    @Redirect(method = {"sourceNeighborCount", "getSlopeDistance"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/Direction$Plane;iterator()Ljava/util/Iterator;"))
    private Iterator<Direction> searchSides(Direction.Plane plane, @Local(argsOnly = true) LevelReader level,
                                           @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        return SurfaceFrame.at(level, pos).sides.iterator();
    }

    @Redirect(method = {"spread", "getNewLiquid", "getSpread"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos below(BlockPos pos, @Local(argsOnly = true) Level level) {
        return pos.relative(SurfaceFrame.at(level, pos).down);
    }

    @Redirect(method = "lambda$getSlopeDistance$2", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos slopeBelow(BlockPos pos, @Local(argsOnly = true) LevelReader level) {
        return pos.relative(SurfaceFrame.at(level, pos).down);
    }

    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos above(BlockPos pos, @Local(argsOnly = true) Level level) {
        return pos.relative(SurfaceFrame.at(level, pos).up);
    }

    @ModifyExpressionValue(method = "getNewLiquid", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction aboveFace(Direction original, @Local(argsOnly = true) Level level,
                                @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).up;
    }

    @ModifyExpressionValue(method = "spread", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction belowFace(Direction original, @Local(argsOnly = true) Level level,
                                @Local(argsOnly = true) BlockPos pos) {
        return SurfaceFrame.at(level, pos).down;
    }

    @ModifyExpressionValue(method = "isWaterHole", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction holeFace(Direction original, @Local(argsOnly = true) BlockGetter level,
                               @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        return SurfaceFrame.at(level, pos).down;
    }

    // Slope searches can bend across a ridge. All three deltas are small
    // (water searches four cells), so they fit in the existing short key.
    @Redirect(method = "getSpread", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;getCacheKey(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)S"))
    private short firstKey(BlockPos origin, BlockPos pos, @Local(argsOnly = true) Level level) {
        return SurfaceFrame.slopeKey(level, origin, pos);
    }

    @Redirect(method = "getSlopeDistance", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FlowingFluid;getCacheKey(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)S"))
    private short slopeKey(BlockPos origin, BlockPos pos, @Local(argsOnly = true) LevelReader level) {
        return SurfaceFrame.slopeKey(level, origin, pos);
    }
}
