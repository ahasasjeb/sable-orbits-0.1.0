package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(AbstractHurtingProjectile.class)
abstract class SpaceInertiaMixin {
    @ModifyArg(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;", ordinal = 1))
    private double noDrag(double factor) {
        return GravityFields.vacuum((AbstractHurtingProjectile) (Object) this) ? 1 : factor;
    }
}
