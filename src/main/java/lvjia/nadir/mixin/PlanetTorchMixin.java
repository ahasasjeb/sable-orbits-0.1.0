package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfacePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(BaseTorchBlock.class)
abstract class PlanetTorchMixin {
    @ModifyExpressionValue(method="canSurvive",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction support(Direction original,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos pos) {
        return SurfaceFrame.at(level,pos).up;
    }
}

@Mixin(StandingAndWallBlockItem.class)
abstract class PlanetTorchItemMixin {
    @ModifyExpressionValue(method="getPlacementState",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/item/context/BlockPlaceContext;getNearestLookingDirections()[Lnet/minecraft/core/Direction;"))
    private Direction[] torch(Direction[] dirs, @Local(argsOnly=true) BlockPlaceContext ctx) {
        var item = (StandingAndWallBlockItem)(Object)this;
        return (item.getBlock() instanceof BaseTorchBlock || item.getBlock() instanceof StandingSignBlock) ? SurfacePlacement.localDirections(ctx,dirs) : dirs;
    }
}

@Mixin({WallTorchBlock.class,CocoaBlock.class,VineBlock.class,LanternBlock.class,WallSignBlock.class})
abstract class PlanetAttachedDirectionMixin {
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/item/context/BlockPlaceContext;getNearestLookingDirections()[Lnet/minecraft/core/Direction;"))
    private Direction[] directions(Direction[] dirs, @Local(argsOnly=true) BlockPlaceContext ctx) {
        return SurfacePlacement.localDirections(ctx,dirs);
    }
}

@Mixin(WallTorchBlock.class)
abstract class PlanetWallTorchMixin {
    @ModifyVariable(method="canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at=@At("HEAD"),argsOnly=true)
    private static Direction attach(Direction local,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(local);
    }
}

@Mixin(RedstoneTorchBlock.class)
abstract class PlanetTorchPowerMixin {
    @Redirect(method="hasNeighborSignal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos contact(BlockPos p,@Local(argsOnly=true) Level level){ return p.relative(SurfaceFrame.at(level,p).down); }
    @ModifyExpressionValue(method="hasNeighborSignal",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction input(Direction d,@Local(argsOnly=true) Level level,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(level,p).down;}
    @ModifyExpressionValue(method="getSignal",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction weak(Direction d,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(level,p).up;}
    @ModifyExpressionValue(method="getDirectSignal",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction strong(Direction d,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(level,p).down;}
}

@Mixin(RedstoneWallTorchBlock.class)
abstract class PlanetWallPowerMixin {
    @ModifyExpressionValue(method="hasNeighborSignal",at=@At(value="INVOKE",target="Lnet/minecraft/core/Direction;getOpposite()Lnet/minecraft/core/Direction;"))
    private Direction input(Direction d,@Local(argsOnly=true) Level level,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(level,p).toPlot(d);}
    @ModifyVariable(method="getSignal",at=@At("HEAD"),argsOnly=true)
    private Direction weak(Direction d,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(level,p).toLocal(d);}
}

@Mixin({TorchBlock.class,WallTorchBlock.class,RedstoneTorchBlock.class,RedstoneWallTorchBlock.class})
abstract class PlanetTorchParticlesMixin {
    @Redirect(method="animateTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void flame(Level level,ParticleOptions particle,double x,double y,double z,double vx,double vy,double vz,
                       @Local(argsOnly=true) BlockPos p) {
        var f=SurfaceFrame.at(level,p);
        if (f==SurfaceFrame.TOP) { level.addParticle(particle,x,y,z,vx,vy,vz); return; }
        var center=Vec3.atCenterOf(p);
        var q=f.rotate(x-center.x,y-center.y,z-center.z).add(center);
        var v=f.rotate(vx,vy,vz);
        level.addParticle(particle,q.x,q.y,q.z,v.x,v.y,v.z);
    }
}
