package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import lvjia.nadir.world.PlanetTerrain;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfaceNativeCollider;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Sable bakes one collider per block state at a synthetic origin. Select a
 * chart-specific variant at both the section upload and individual edit paths.
 * Detached Create contraptions and ordinary plots still use stock shapes. */
@Mixin(value = RapierPhysicsPipeline.class, remap = false)
abstract class PlanetRapierMixin {
    @Shadow @Final private ServerLevel level;
    @Unique private static final String BAKERY = "Ldev/ryanhcode/sable/physics/impl/rapier/collider/RapierVoxelColliderBakery;getPhysicsDataForBlock(Lnet/minecraft/world/level/block/state/BlockState;)Ldev/ryanhcode/sable/physics/impl/rapier/collider/RapierVoxelColliderData;";

    @WrapOperation(method = "handleChunkSectionAddition", at = @At(value = "INVOKE", target = BAKERY))
    private RapierVoxelColliderData upload(RapierVoxelColliderBakery bakery, BlockState state,
                                          Operation<RapierVoxelColliderData> original, @Local BlockPos pos) {
        return nadir$at(bakery,state,pos,original);
    }
    @WrapOperation(method = "handleBlockChange", at = @At(value = "INVOKE", target = BAKERY, ordinal = 0))
    private RapierVoxelColliderData neighbour(RapierVoxelColliderBakery bakery, BlockState state,
                                             Operation<RapierVoxelColliderData> original, @Local(ordinal = 1) BlockPos pos) {
        return nadir$at(bakery,state,pos,original);
    }
    @WrapOperation(method = "handleBlockChange", at = @At(value = "INVOKE", target = BAKERY, ordinal = 1))
    private RapierVoxelColliderData edited(RapierVoxelColliderBakery bakery, BlockState state,
                                          Operation<RapierVoxelColliderData> original, @Local(ordinal = 0) BlockPos pos) {
        return nadir$at(bakery,state,pos,original);
    }
    @Unique private RapierVoxelColliderData nadir$at(RapierVoxelColliderBakery bakery, BlockState state, BlockPos pos,
                                               Operation<RapierVoxelColliderData> original) {
        var vanilla = original.call(bakery,state);
        if (vanilla == null || !PlanetaryWorld.isSurface(level)) return vanilla;
        var variants = (SurfaceNativeCollider) bakery;
        if (!variants.nadir$hasOrientableShape(state)) return vanilla;
        var body = Sable.HELPER.getContaining(level,pos);
        // Only the persisted Earth surface plot has a verified native positive
        // control. Other celestial plots (including Moon) retain upstream Sable
        // colliders until their independent full-cube contact can be established.
        if (body == null || !(body.getPlot() instanceof PlanetTerrain.Mass terrain)
                || !terrain.sableOrbits$earth()) return vanilla;
        var frame = SurfaceFrame.at(body.getPlot().getCenterBlock(),pos);
        return frame == SurfaceFrame.TOP ? vanilla : variants.nadir$variant(state,frame,vanilla);
    }
}
