package lvjia.nadir.mixin.rail;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.rail.PlanetCartTrack;
import lvjia.nadir.world.rail.PlanetCartDrive;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.MinecartFurnace;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Furnace motor state is intrinsically two dimensional; keep its native saved values in rail axes. */
@Mixin(MinecartFurnace.class)
abstract class PlanetFurnaceCartMixin implements PlanetCartDrive.Motor {
    @Shadow public double xPush;
    @Shadow public double zPush;
    @Inject(method="interact",at=@At(value="FIELD",target="Lnet/minecraft/world/entity/vehicle/MinecartFurnace;zPush:D",opcode=Opcodes.PUTFIELD,shift=At.Shift.AFTER))
    private void pushFromPlayer(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> ci) {
        var cart=(MinecartFurnace)(Object)this;
        var f=PlanetCartTrack.frame(cart);
        if(f==null) return;
        var host=Sable.HELPER.getContaining(cart);
        var position=Sable.HELPER.getContaining(player)==host?player.position():
                host.logicalPose().transformPositionInverse(Sable.HELPER.projectOutOfSubLevel(cart.level(),player.position()));
        var v=PlanetCartTrack.toLocal(f,cart.position().subtract(position));
        xPush=v.x; zPush=v.z;
    }
    @Override public void nadir$alignMotor(Vec3 localSpeed) {
        double power=xPush*xPush+zPush*zPush;
        if(power>1e-4 && localSpeed.horizontalDistanceSqr()>.001) {
            double scale=Math.sqrt(power)/localSpeed.horizontalDistance();
            xPush=localSpeed.x*scale; zPush=localSpeed.z*scale;
        }
    }
}
