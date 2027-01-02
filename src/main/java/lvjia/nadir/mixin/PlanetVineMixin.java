package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.VineBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Vines only encode local UP and four tangent attachment faces. */
@Mixin(VineBlock.class)
abstract class PlanetVineMixin {
    @Redirect(method={"getUpdatedState","canSupportAtFace"},at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos upper(BlockPos p,@Local(argsOnly=true) BlockGetter level){return p.relative(SurfaceFrame.at(level,p).up);}
    @ModifyArg(method="canSupportAtFace",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"),index=0)
    private Direction support(Direction d,@Local(argsOnly=true) BlockGetter l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).toPlot(d);}
    @ModifyArg(method={"getUpdatedState","canSupportAtFace"},at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/VineBlock;isAcceptableNeighbour(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),index=2)
    private Direction face(Direction d,@Local(argsOnly=true) BlockGetter l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).toPlot(d);}
    @ModifyArg(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/VineBlock;isAcceptableNeighbour(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),index=2)
    private Direction growFace(Direction d,@Local(argsOnly=true) ServerLevel l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).toPlot(d);}
    @ModifyArg(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"),index=0)
    private Direction growSide(Direction d,@Local(argsOnly=true) ServerLevel l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).toPlot(d);}
    @Redirect(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos growUp(BlockPos p,@Local(argsOnly=true) ServerLevel level){return p.relative(SurfaceFrame.at(level,p).up);}
    @Redirect(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos growDown(BlockPos p,@Local(argsOnly=true) ServerLevel level){return p.relative(SurfaceFrame.at(level,p).down);}
    @ModifyArg(method="canSpread",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/BlockGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),index=0)
    private BlockPos canopy(BlockPos p,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos origin){
        var f=SurfaceFrame.at(level,origin);
        return f==SurfaceFrame.TOP ? p : f.offset(origin,p.getX()-origin.getX(),p.getY()-origin.getY(),p.getZ()-origin.getZ());
    }
    @ModifyExpressionValue(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;getY()I",ordinal=0))
    private int upperBound(int y,@Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos p){
        var f=SurfaceFrame.at(level,p);
        return f==SurfaceFrame.TOP?y:level.isOutsideBuildHeight(p.relative(f.up))?level.getMaxBuildHeight():level.getMinBuildHeight();
    }
    @ModifyExpressionValue(method="randomTick",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;getY()I",ordinal=1))
    private int lowerBound(int y,@Local(argsOnly=true) ServerLevel level,@Local(argsOnly=true) BlockPos p){
        var f=SurfaceFrame.at(level,p);
        return f==SurfaceFrame.TOP?y:level.isOutsideBuildHeight(p.relative(f.down))?level.getMinBuildHeight():level.getMaxBuildHeight();
    }
}
