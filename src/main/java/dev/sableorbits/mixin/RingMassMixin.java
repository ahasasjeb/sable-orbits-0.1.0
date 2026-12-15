package dev.sableorbits.mixin;

import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.util.LevelAccelerator;
import dev.sableorbits.SableOrbits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scale natural block clusters to their role in the solar system. */
@Mixin(value = PhysicsBlockPropertyHelper.class, remap = false)
abstract class RingMassMixin {
    @Inject(method = "getMass", at = @At("RETURN"), cancellable = true)
    private static void ringMass(BlockGetter getter, BlockPos pos, BlockState state,
                                 CallbackInfoReturnable<Double> result) {
        // Sable uses a cached chunk reader when rebuilding a body's mass from its plot.
        if (getter instanceof LevelAccelerator cached) getter = cached.getChunk(pos).getLevel();
        if (getter instanceof ServerLevel level) {
            double mass = SableOrbits.naturalMass(level, pos, state, result.getReturnValueD());
            if (mass > 0) result.setReturnValue(mass);
        }
    }
}
