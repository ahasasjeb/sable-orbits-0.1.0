package dev.sableorbits.mixin;

import dev.sableorbits.gravity.GravityFields;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin({FallingBlockEntity.class, PrimedTnt.class, AbstractArrow.class, ThrowableProjectile.class,
        FishingHook.class, LlamaSpit.class})
abstract class SpaceDragMixin {
    @ModifyArg(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;"))
    private double noDrag(double factor) {
        return GravityFields.vacuum((Entity) (Object) this) ? 1 : factor;
    }
}
