package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfacePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(DoorBlock.class)
abstract class PlanetDoorMixin {
    @ModifyExpressionValue(method = "getHinge", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/context/BlockPlaceContext;getHorizontalDirection()Lnet/minecraft/core/Direction;"))
    private Direction heading(Direction direction, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return SurfacePlacement.horizontal(ctx, direction);
    }

    @ModifyExpressionValue(method = "getHinge", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/context/BlockPlaceContext;getClickLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 hingePoint(Vec3 hit, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return SurfacePlacement.localHit(ctx, hit);
    }

    @Redirect(method = "getHinge", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos secondRow(BlockPos p, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(), p).up);
    }

    @ModifyArg(method = "getHinge", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"), index = 0)
    private Direction hingeNeighbour(Direction direction, @Local(argsOnly = true) BlockPlaceContext ctx) {
        return SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos()).toPlot(direction);
    }

    @ModifyArg(method = "neighborChanged", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"), index = 0)
    private Direction otherHalf(Direction local, @Local(argsOnly = true) Level level,
                                @Local(argsOnly = true, ordinal = 0) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(local);
    }

    @ModifyExpressionValue(method = "canSurvive", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction support(Direction up, @Local(argsOnly = true) LevelReader level, @Local(argsOnly = true) BlockPos p) {
        return SurfaceFrame.at(level,p).up;
    }
}

/** DoubleHighBlockItem clears the upper cell before block placement. Never
 * erase an unrelated block at global +Y when a player uses a flower/door item. */
@Mixin(DoubleHighBlockItem.class)
abstract class PlanetDoubleItemMixin {
    @Redirect(method = "placeBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos upperCell(BlockPos p, @Local(argsOnly = true) BlockPlaceContext ctx, @Local(argsOnly = true) BlockState placed) {
        return placed.getBlock() instanceof DoublePlantBlock || placed.getBlock() instanceof DoorBlock
                ? p.relative(SurfaceFrame.at(ctx.getLevel(), p).up) : p.above();
    }
}
