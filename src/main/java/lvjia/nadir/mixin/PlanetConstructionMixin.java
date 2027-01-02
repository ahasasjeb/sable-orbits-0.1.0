package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.SmallDripleafBlock;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Local HALF is intentionally kept as the vanilla state, including on the
 * underside. Actual clicked face/height must be expressed in that same frame. */
@Mixin({SlabBlock.class, StairBlock.class, TrapDoorBlock.class})
abstract class PlanetConstructionMixin {
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/context/BlockPlaceContext;getClickedFace()Lnet/minecraft/core/Direction;"))
    private Direction clicked(Direction dir,@Local(argsOnly=true) BlockPlaceContext ctx){return SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos()).toLocal(dir);}
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/context/BlockPlaceContext;getClickLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 height(Vec3 hit,@Local(argsOnly=true) BlockPlaceContext ctx){return lvjia.nadir.world.SurfacePlacement.localHit(ctx,hit);}
}
@Mixin(SlabBlock.class)
abstract class PlanetSlabMixin {
    @ModifyExpressionValue(method="canBeReplaced",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/context/BlockPlaceContext;getClickedFace()Lnet/minecraft/core/Direction;"))
    private Direction stacking(Direction dir,@Local(argsOnly=true) BlockPlaceContext ctx){return SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos()).toLocal(dir);}
    @ModifyExpressionValue(method="canBeReplaced",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/context/BlockPlaceContext;getClickLocation()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 height(Vec3 hit,@Local(argsOnly=true) BlockPlaceContext ctx){return lvjia.nadir.world.SurfacePlacement.localHit(ctx,hit);}
}
@Mixin(StairBlock.class)
abstract class PlanetStairMixin {
    @ModifyExpressionValue(method="updateShape",at=@At(value="INVOKE",target="Lnet/minecraft/core/Direction;getAxis()Lnet/minecraft/core/Direction$Axis;"))
    private Direction.Axis horizontalNeighbour(Direction.Axis axis,@Local(argsOnly=true) Direction d,@Local(argsOnly=true) LevelAccessor level,@Local(argsOnly=true,ordinal=0) BlockPos p) {return SurfaceFrame.at(level,p).toLocal(d).getAxis();}
    @Redirect(method={"getStairsShape","canTakeShape"},at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"))
    private static BlockPos neighbour(BlockPos p,Direction d,@Local(argsOnly=true) BlockGetter l){return p.relative(SurfaceFrame.at(l,p).toPlot(d));}
}

@Mixin({StairBlock.class, TrapDoorBlock.class, DoorBlock.class, PinkPetalsBlock.class, BigDripleafBlock.class, SmallDripleafBlock.class})
abstract class PlanetHeadingMixin {
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/context/BlockPlaceContext;getHorizontalDirection()Lnet/minecraft/core/Direction;"))
    private Direction facing(Direction old,@Local(argsOnly=true) BlockPlaceContext ctx){return lvjia.nadir.world.SurfacePlacement.horizontal(ctx,old);}
}
