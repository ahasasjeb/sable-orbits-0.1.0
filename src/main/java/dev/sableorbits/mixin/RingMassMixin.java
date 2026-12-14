package dev.sableorbits.mixin;

import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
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
    @Inject(method = "getMass", at = @At("HEAD"), cancellable = true)
    private static void ringMass(BlockGetter getter, BlockPos pos, BlockState state,
                                 CallbackInfoReturnable<Double> result) {
        if (getter instanceof ServerLevel level) {
            double mass = SableOrbits.fragmentMass(level, pos, state);
            if (mass > 0) result.setReturnValue(mass);
        }
    }
}
