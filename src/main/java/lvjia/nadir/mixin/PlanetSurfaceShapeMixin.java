package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Rotate each shape exactly once, including the vanilla no-context cache path.
 * Cached solidity/support flags are local to a state, not its position. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class PlanetSurfaceShapeMixin {
    @Shadow protected abstract BlockState asState();
    @Shadow public abstract VoxelShape getOcclusionShape(BlockGetter level, BlockPos p);
    @ModifyReturnValue(method="getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;", at=@At("RETURN"))
    private VoxelShape surfaceOutline(VoxelShape s,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p) {
        if (s.isEmpty()||s==Shapes.block()||!SurfaceBlocks.upright(asState())) return s;
        return SurfaceBlocks.orient(s,SurfaceFrame.at(level,p));
    }
    // Do not rotate dynamic fallback: its block.getShape() was already transformed.
    @ModifyExpressionValue(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at=@At(value="FIELD",target="Lnet/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase$Cache;collisionShape:Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape surfaceCachedCollision(VoxelShape s,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p) {
        if (s.isEmpty()||s==Shapes.block()||!SurfaceBlocks.upright(asState())) return s;
        return SurfaceBlocks.orient(s,SurfaceFrame.at(level,p));
    }
    @ModifyArg(method="isFaceSturdy(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/SupportType;)Z",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase$Cache;isFaceSturdy(Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/SupportType;)Z"),index=0)
    private Direction support(Direction d,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceBlocks.upright(asState())?SurfaceFrame.at(level,p).toLocal(d):d;
    }
    @Inject(method="getFaceOcclusionShape",at=@At("HEAD"),cancellable=true)
    private void uncachedFace(BlockGetter level,BlockPos p,Direction d,CallbackInfoReturnable<VoxelShape> out){
        // Full grass cubes and non-occluding foliage have no direction-dependent occlusion.
        if (!SurfaceBlocks.partialOccluder(asState())) return;
        if (SurfaceFrame.at(level,p)!=SurfaceFrame.TOP) out.setReturnValue(Shapes.getFaceShape(getOcclusionShape(level,p),d));
    }
}

// These two blocks return independent constants instead of delegating through the transformed outline.
@Mixin({SnowLayerBlock.class,CactusBlock.class,BambooStalkBlock.class,PitcherCropBlock.class,BigDripleafBlock.class})
abstract class PlanetSurfaceCollisionMixin {
    @ModifyReturnValue(method="getCollisionShape",at=@At("RETURN"))
    private VoxelShape collision(VoxelShape s,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceBlocks.orient(s,SurfaceFrame.at(level,p));
    }
}

@Mixin(SnowLayerBlock.class)
abstract class PlanetSnowShapeMixin {
    @ModifyReturnValue(method={"getBlockSupportShape","getVisualShape"},at=@At("RETURN"))
    private VoxelShape snow(VoxelShape s,@Local(argsOnly=true) BlockGetter level,@Local(argsOnly=true) BlockPos p) {
        return SurfaceBlocks.orient(s,SurfaceFrame.at(level,p));
    }
}


// Vanilla's face-pair cache key contains only the two states and direction,
// not the chart. Run its ordinary face-shape comparison without reading or
// polluting that cache when either side has position-dependent geometry.
@Mixin(Block.class)
abstract class PlanetFaceCullMixin {
    @Inject(method = "shouldRenderFace", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/level/block/Block;OCCLUSION_CACHE:Ljava/lang/ThreadLocal;"), cancellable = true)
    private static void partialFace(BlockState state, BlockGetter view, BlockPos p, Direction d, BlockPos q,
                                    CallbackInfoReturnable<Boolean> result, @Local(ordinal = 1) BlockState other) {
        if (!(SurfaceBlocks.partialOccluder(state) && SurfaceFrame.at(view, p) != SurfaceFrame.TOP)
                && !(SurfaceBlocks.partialOccluder(other) && SurfaceFrame.at(view, q) != SurfaceFrame.TOP)) return;
        var face = state.getFaceOcclusionShape(view, p, d);
        result.setReturnValue(face.isEmpty() || Shapes.joinIsNotEmpty(face,
                other.getFaceOcclusionShape(view, q, d.getOpposite()), BooleanOp.ONLY_FIRST));
    }
}
