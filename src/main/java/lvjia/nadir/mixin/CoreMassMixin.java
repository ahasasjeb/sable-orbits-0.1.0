package lvjia.nadir.mixin;

import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import lvjia.nadir.universe.SurfaceBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Sable's two mass passes normally skip blocks with an empty collision shape. */
@Mixin(value = MassTracker.class, remap = false)
abstract class CoreMassMixin {
    @Redirect(method = "build", require = 2, at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/physics/chunk/VoxelNeighborhoodState;isSolid(Lnet/minecraft/world/level/BlockGetter;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private static boolean includeCore(BlockGetter level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof SurfaceBlock || VoxelNeighborhoodState.isSolid(level, pos, state);
    }
}
