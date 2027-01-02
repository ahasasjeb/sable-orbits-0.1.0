package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.motion.SurfaceThrows;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrowableProjectile.class)
abstract class PlanetThrownMixin extends Projectile implements SurfaceThrows.Falling {
    private PlanetThrownMixin(EntityType<? extends Projectile> type, Level level) { super(type, level); }

    @Override public double nadir$defaultThrowGravity() { return getDefaultGravity(); }

    @Inject(method="<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;)V", at=@At("RETURN"))
    private void nadir$surfaceOrigin(EntityType<? extends ThrowableProjectile> type, LivingEntity owner, Level level, CallbackInfo ci) {
        if (owner instanceof Player p && PlanetaryWorld.isSurface(level)) SurfaceThrows.release(this, p);
    }

    @ModifyExpressionValue(method="tick", at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/ThrowableProjectile;isInWater()Z"))
    private boolean nadir$plotWater(boolean vanilla, @Share("ground") LocalRef<PlanetAtlas> ground,
                                     @Share("spaceDrag") LocalBooleanRef spaceDrag) {
        if (!PlanetaryWorld.inOrbit(this) || GravityFields.active(this)) return vanilla;
        spaceDrag.set(true);
        var surface = PlanetAtlas.near(this);
        ground.set(surface);
        return vanilla || surface != null && SurfaceThrows.inPlotWater(this,surface);
    }

    @WrapOperation(method="tick", at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 nadir$relativeDrag(Vec3 velocity, double factor, Operation<Vec3> vanilla,
                                    @Share("ground") LocalRef<PlanetAtlas> ground,
                                    @Share("spaceDrag") LocalBooleanRef spaceDrag) {
        if (!spaceDrag.get()) return vanilla.call(velocity, factor);
        var surface = ground.get();
        if (surface == null) return vanilla.call(velocity, 1.);
        var frame = SurfaceThrows.carry(surface.body(), position());
        return vanilla.call(velocity.subtract(frame), factor).add(frame);
    }
}
