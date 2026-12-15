package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(FishingHook.class)
abstract class SpaceHookMixin {
    // The fishing float uses a fixed vertical acceleration instead of Entity.getGravity().
    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = -0.03))
    private double zeroGravity(double y) {
        return SableOrbits.isSpace(((FishingHook) (Object) this).level()) ? 0 : y;
    }
}
