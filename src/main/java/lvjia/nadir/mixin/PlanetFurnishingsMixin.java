package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfacePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import java.util.stream.StreamSupport;

/** Retain native support rules and state properties, expressed in the local chart. */
@Mixin(LanternBlock.class)
abstract class PlanetLanternMixin {
    @ModifyExpressionValue(method="canSurvive",at=@At(value="INVOKE",
            target="Lnet/minecraft/core/Direction;getOpposite()Lnet/minecraft/core/Direction;",ordinal=0))
    private Direction support(Direction dir,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(dir);
    }
}

@Mixin(CandleBlock.class)
abstract class PlanetCandleSupportMixin {
    @ModifyExpressionValue(method="canSurvive",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction support(Direction dir,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceFrame.at(level,p).up;
    }
}

@Mixin(CandleCakeBlock.class)
abstract class PlanetCandleCakeMixin {
    @Redirect(method="useItemOn",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/block/CandleCakeBlock;candleHit(Lnet/minecraft/world/phys/BlockHitResult;)Z"))
    private boolean localCandleHit(BlockHitResult hit,@Local(argsOnly=true) Level level) {
        BlockPos p=hit.getBlockPos();
        var f=SurfaceFrame.at(level,p);
        Vec3 v=hit.getLocation().subtract(Vec3.atCenterOf(p));
        return v.get(f.up.getAxis())*f.up.getAxisDirection().getStep()>0;
    }
}

@Mixin(AbstractCandleBlock.class)
abstract class PlanetCandleParticlesMixin {
    @ModifyExpressionValue(method="animateTick",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/block/AbstractCandleBlock;getParticleOffsets(Lnet/minecraft/world/level/block/state/BlockState;)Ljava/lang/Iterable;"))
    private Iterable<Vec3> flame(Iterable<Vec3> offsets,@Local(argsOnly=true) Level level,@Local(argsOnly=true) BlockPos p) {
        return rotated(offsets,SurfaceFrame.at(level,p));
    }
    @ModifyExpressionValue(method="extinguish",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/block/AbstractCandleBlock;getParticleOffsets(Lnet/minecraft/world/level/block/state/BlockState;)Ljava/lang/Iterable;"))
    private static Iterable<Vec3> smoke(Iterable<Vec3> offsets,@Local(argsOnly=true) LevelAccessor level,@Local(argsOnly=true) BlockPos p) {
        return rotated(offsets,SurfaceFrame.at(level,p));
    }
    @org.spongepowered.asm.mixin.Unique
    private static Iterable<Vec3> rotated(Iterable<Vec3> offsets,SurfaceFrame f) {
        if(f==SurfaceFrame.TOP) return offsets;
        return StreamSupport.stream(offsets.spliterator(),false)
                .map(v -> f.rotate(v.x-.5,v.y-.5,v.z-.5).add(.5,.5,.5)).toList();
    }
}

@Mixin(StandingSignBlock.class)
abstract class PlanetStandingSignMixin {
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/item/context/BlockPlaceContext;getRotation()F"))
    private float yaw(float original,@Local(argsOnly=true) BlockPlaceContext ctx) {
        return SurfacePlacement.yaw(ctx,original);
    }
}

@Mixin(WallSignBlock.class)
abstract class PlanetWallSignMixin {
    @ModifyArg(method="canSurvive",at=@At(value="INVOKE",
            target="Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"),index=0)
    private Direction wall(Direction dir,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceFrame.at(level,p).toPlot(dir);
    }
}
