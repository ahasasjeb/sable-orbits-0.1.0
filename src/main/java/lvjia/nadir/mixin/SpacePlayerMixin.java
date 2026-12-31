package lvjia.nadir.mixin;

import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class SpacePlayerMixin extends LivingEntity {
    @Unique private final SurfaceWalker nadir$walker = new SurfaceWalker();

    private SpacePlayerMixin(net.minecraft.world.entity.EntityType<? extends LivingEntity> type, net.minecraft.world.level.Level level) {
        super(type, level);
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void walkPlanet(Vec3 input, CallbackInfo ci) {
        var player = (Player) (Object) this;
        if (player.isLocalPlayer() && nadir$walker.travel(player, input, jumping)) ci.cancel();
    }

    @Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
    private void surfacePose(Pose pose, CallbackInfoReturnable<Boolean> result) {
        var player = (Player) (Object) this;
        var surface = SurfaceWalker.surface(player);
        if (surface != null) {
            result.setReturnValue(SurfaceWalker.fits(player, surface, player.getDimensions(pose).height()));
        }
    }

    @ModifyArg(method = "aiStep", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private AABB surfacePickup(AABB vanilla) {
        var surface = SurfaceWalker.surface((Player) (Object) this);
        if (surface == null) return vanilla;
        var feet = position().add(0, SurfaceWalker.RADIUS, 0);
        var up = surface.worldUp().mul(getBbHeight() - 2 * SurfaceWalker.RADIUS);
        return new AABB(feet, feet.add(up.x, up.y, up.z)).inflate(1.25);
    }

    // Let vanilla travel apply friction and creative flight. Disable the other
    // sources of vertical input without clearing impulses already on the player.
    @Inject(method = {"isAffectedByFluids", "isSwimming", "tryToStartFallFlying"}, at = @At("HEAD"), cancellable = true)
    private void disableVerticalInput(CallbackInfoReturnable<Boolean> result) {
        if (GravityFields.vacuum((Player) (Object) this)) result.setReturnValue(false);
    }

    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void disableJump(CallbackInfo ci) {
        if (GravityFields.vacuum(this) || SurfaceWalker.surface((Player) (Object) this) != null) ci.cancel();
    }
}
