package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfaceNativeCollider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Reuse the installed bakery's exact material, volume, liquid, callback and
 * box clipping logic. The wrapped shape is the only different input. Native
 * handles are persistent like Sable's own memoization: at most one additional
 * handle per directional state/face, none for unchanged/full/empty shapes. */
@Mixin(value = RapierVoxelColliderBakery.class, remap = false)
abstract class PlanetColliderBakeryMixin implements SurfaceNativeCollider {
    @Shadow private RapierVoxelColliderData buildPhysicsDataForBlock(BlockState state) { throw new AssertionError(); }
    @Unique private final Map<BlockState,Material> nadir$baseMaterial = new IdentityHashMap<>();
    @Unique private final Map<BlockState,VoxelShape> nadir$baseShapes = new IdentityHashMap<>();
    @Unique private final Map<SurfaceFrame,Map<BlockState,RapierVoxelColliderData>> nadir$variants = new EnumMap<>(SurfaceFrame.class);
    @Unique private VoxelShape nadir$baking;
    @Unique private BlockState nadir$bakingState;

    @WrapOperation(method = "buildPhysicsDataForBlock", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;createVoxelColliderEntry(DDDZLdev/ryanhcode/sable/api/physics/callback/BlockSubLevelCollisionCallback;)Ldev/ryanhcode/sable/physics/impl/rapier/collider/RapierVoxelColliderData;"))
    private RapierVoxelColliderData material(double friction,double volume,double restitution,boolean liquid,
                                              BlockSubLevelCollisionCallback callback, Operation<RapierVoxelColliderData> original,
                                              @Local(argsOnly=true) BlockState state) {
        if (nadir$bakingState == state) {
            // A later chart must use the metadata (and actual callback instance)
            // of this pipeline's original state, even if a config/provider changed.
            var m = nadir$baseMaterial.get(state);
            return original.call(m.friction(),m.volume(),m.restitution(),m.liquid(),m.callback());
        }
        if (!liquid && SurfaceBlocks.upright(state) && !(state.getBlock() instanceof BlockSubLevelCollisionShape))
            nadir$baseMaterial.put(state,new Material(friction,volume,restitution,false,callback));
        return original.call(friction,volume,restitution,liquid,callback);
    }

    @ModifyExpressionValue(method = "buildPhysicsDataForBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape shape(VoxelShape shape, @Local(argsOnly = true) BlockState state) {
        if (nadir$bakingState == state) return nadir$baking;
        // Custom BlockSubLevelCollisionShape providers and liquid entries do not
        // take this path. They keep their explicitly supplied native geometry.
        if (shape.isEmpty() || shape == Shapes.block()) nadir$baseMaterial.remove(state);
        else if (nadir$baseMaterial.containsKey(state)) nadir$baseShapes.put(state,shape);
        return shape;
    }

    @Override public boolean nadir$hasOrientableShape(BlockState state) {
        return nadir$baseShapes.containsKey(state);
    }

    @Override public RapierVoxelColliderData nadir$variant(BlockState state,SurfaceFrame frame,RapierVoxelColliderData original) {
        var base = nadir$baseShapes.get(state);
        if (base == null) return original;
        var variants = nadir$variants.computeIfAbsent(frame,f -> new IdentityHashMap<>());
        return variants.computeIfAbsent(state,s -> {
            var rotated = SurfaceBlocks.orient(base,frame);
            if (!Shapes.joinIsNotEmpty(base,rotated,BooleanOp.NOT_SAME)) return original;
            // The original Sable bakery is single-threaded per pipeline. Scope
            // the alternate shape exactly around the private native constructor.
            var before = nadir$baking;
            var previousState = nadir$bakingState;
            nadir$baking = rotated;
            nadir$bakingState = s;
            try { return buildPhysicsDataForBlock(s); }
            finally { nadir$baking = before; nadir$bakingState = previousState; }
        });
    }
}
