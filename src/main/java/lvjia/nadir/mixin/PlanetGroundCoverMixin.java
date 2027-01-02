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

@Mixin({SnowyDirtBlock.class,FarmBlock.class,DirtPathBlock.class})
abstract class PlanetGroundCoverMixin {
    @ModifyExpressionValue(method="updateShape",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction surface(Direction old,@Local(argsOnly=true) LevelAccessor level,@Local(argsOnly=true,ordinal=0) BlockPos p){return SurfaceFrame.at(level,p).up;}
}
@Mixin(SnowyDirtBlock.class)
abstract class PlanetSnowyMixin {
    @Redirect(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos cover(BlockPos p,@Local(argsOnly=true) BlockPlaceContext ctx){return p.relative(SurfaceFrame.at(ctx.getLevel(),p).up);}
}
@Mixin({FarmBlock.class,DirtPathBlock.class,CactusBlock.class})
abstract class PlanetCanopyMixin {
    @Redirect(method="canSurvive",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos above(BlockPos p,@Local(argsOnly=true) LevelReader l){return p.relative(SurfaceFrame.at(l,p).up);}
}
@Mixin(SpreadingSnowyDirtBlock.class)
abstract class PlanetGrassSpreadMixin {
    @Redirect(method={"canBeGrass","canPropagate"},at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos cover(BlockPos p,@Local(argsOnly=true) LevelReader l){return p.relative(SurfaceFrame.at(l,p).up);}
    @ModifyExpressionValue(method="canBeGrass",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private static Direction upwards(Direction old,@Local(argsOnly=true) LevelReader l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).up;}
    @Redirect(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos light(BlockPos p,@Local(argsOnly=true) ServerLevel l){return p.relative(SurfaceFrame.at(l,p).up);}
    @Redirect(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private BlockPos surfaceNeighbour(BlockPos p,int x,int y,int z,@Local(argsOnly=true) ServerLevel l){return SurfaceFrame.at(l,p).offset(p,x,y,z);}
}

@Mixin(GrassBlock.class)
abstract class PlanetGrassMealMixin {
    @Redirect(method="isValidBonemealTarget",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos clear(BlockPos p,@Local(argsOnly=true) LevelReader l){return p.relative(SurfaceFrame.at(l,p).up);}
    @Redirect(method="performBonemeal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos start(BlockPos p,@Local(argsOnly=true) ServerLevel l){return p.relative(SurfaceFrame.at(l,p).up);}
    @Redirect(method="performBonemeal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private BlockPos next(BlockPos p,int x,int y,int z,@Local(argsOnly=true) ServerLevel l){return SurfaceFrame.at(l,p).offset(p,x,y,z);}
    @Redirect(method="performBonemeal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos soil(BlockPos p,@Local(argsOnly=true) ServerLevel l){return p.relative(SurfaceFrame.at(l,p).down);}
}

@Mixin(FarmBlock.class)
abstract class PlanetFarmMixin {
    @Redirect(method="shouldMaintainFarmland",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos crop(BlockPos p,@Local(argsOnly=true) BlockGetter l){return p.relative(SurfaceFrame.at(l,p).up);}
    @Redirect(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos rain(BlockPos p,@Local(argsOnly=true) ServerLevel l){return p.relative(SurfaceFrame.at(l,p).up);}
    @Redirect(method="isNearWater",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private static BlockPos waterExtent(BlockPos p,int x,int y,int z,@Local(argsOnly=true) LevelReader l){return SurfaceFrame.at(l,p).offset(p,x,y,z);}
}

@Mixin(SnowLayerBlock.class)
abstract class PlanetSnowSupportMixin {
    @ModifyExpressionValue(method="canSurvive",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction soil(Direction old,@Local(argsOnly=true) LevelReader l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).up;}
    @ModifyExpressionValue(method="canBeReplaced",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction stack(Direction old,@Local(argsOnly=true) BlockPlaceContext ctx){return SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos()).up;}
}
