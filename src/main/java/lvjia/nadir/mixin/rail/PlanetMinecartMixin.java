package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartContact;
import lvjia.nadir.world.rail.PlanetCartScope;
import lvjia.nadir.world.rail.PlanetCartDrive;
import lvjia.nadir.world.rail.PlanetCartRider;
import lvjia.nadir.world.rail.PlanetCartTrack;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only swap the server rail lookup and movement step. Keep the original cart tick,
 * interaction, native collision sweeps, subclass ticks, water, damage and vanilla rail callbacks. */
@Mixin(AbstractMinecart.class)
abstract class PlanetMinecartMixin extends VehicleEntity implements PlanetCartDrive.Access {
    @Unique private SurfaceFrame nadir$cartFace;
    @Unique private PlanetCartTrack nadir$cartRail;
    @Unique private Vec3 nadir$cartStart;
    @Shadow protected abstract void applyNaturalSlowdown();
    protected PlanetMinecartMixin(EntityType<?> type, Level level) { super(type,level); }
    @Override public void nadir$slowInRailFrame() { applyNaturalSlowdown(); }

    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/vehicle/AbstractMinecart;applyGravity()V"))
    private void findCartSurface(AbstractMinecart cart, Operation<Void> original) {
        nadir$cartFace=PlanetCartTrack.frame(cart);
        nadir$cartRail=null;
        if(nadir$cartFace==null) { original.call(cart); return; }
        nadir$cartStart=position();
        // On the top Sable already runs the full vanilla rail solver in the right axes.
        if(nadir$cartFace!=SurfaceFrame.TOP) nadir$cartRail=PlanetCartTrack.at(cart,position());
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",ordinal=0))
    private BlockState doNotSeekWorldDown(Level level, BlockPos pos, Operation<BlockState> original) {
        return nadir$cartFace==null || nadir$cartFace==SurfaceFrame.TOP?original.call(level,pos):Blocks.AIR.defaultBlockState();
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",ordinal=1))
    private BlockState surfaceRail(Level level, BlockPos pos, Operation<BlockState> original) {
        if(nadir$cartFace==null || nadir$cartFace==SurfaceFrame.TOP) return original.call(level,pos);
        return nadir$cartRail==null?Blocks.AIR.defaultBlockState():nadir$cartRail.state();
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/vehicle/AbstractMinecart;moveAlongTrack(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void surfaceRailStep(AbstractMinecart cart,BlockPos pos,BlockState state,Operation<Void> original) {
        if(nadir$cartRail==null) original.call(cart,pos,state);
        else PlanetCartDrive.rail(cart,nadir$cartRail);
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/vehicle/AbstractMinecart;activateMinecart(IIIZ)V"))
    private void surfaceActivator(AbstractMinecart cart,int x,int y,int z,boolean power,Operation<Void> original) {
        if(nadir$cartRail!=null) { var p=nadir$cartRail.pos(); x=p.getX(); y=p.getY(); z=p.getZ(); }
        original.call(cart,x,y,z,power);
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/vehicle/AbstractMinecart;comeOffTrack()V"))
    private void offSurfaceRail(AbstractMinecart cart,Operation<Void> original) {
        if(nadir$cartFace==null) { original.call(cart); return; }
        var body=Sable.HELPER.getContaining(cart);
        var world=body.logicalPose().transformPosition(position());
        var surface=PlanetAtlas.near(level(),world.x,world.y,world.z);
        double g=isNoGravity() || surface==null || surface.body()!=body?0:surface.gravity()*(isInWater()?.005:.04);
        PlanetCartDrive.off(cart,nadir$cartFace,g);
    }

    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private AABB tangentCollisionBounds(AABB box,double x,double y,double z,Operation<AABB> original) {
        if(nadir$cartFace!=null && nadir$cartFace!=SurfaceFrame.TOP) {
            var v=nadir$cartFace.rotate(x,y,z);
            x=Math.abs(v.x); y=Math.abs(v.y); z=Math.abs(v.z);
        }
        return original.call(box,x,y,z);
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;horizontalDistanceSqr()D"))
    private double tangentSpeedSq(Vec3 v,Operation<Double> original) {
        return nadir$cartFace==null || nadir$cartFace==SurfaceFrame.TOP?original.call(v):
                PlanetCartTrack.toLocal(nadir$cartFace,v).horizontalDistanceSqr();
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;push(Lnet/minecraft/world/entity/Entity;)V"))
    private void contactEntity(Entity other,Entity thisCart,Operation<Void> original) {
        if(nadir$cartFace==null || other instanceof AbstractMinecart || ((AbstractMinecart)thisCart).getCollisionHandler()!=null) original.call(other,thisCart);
        else PlanetCartContact.push((AbstractMinecart)thisCart,other,nadir$cartFace);
    }
    @Inject(method="push(Lnet/minecraft/world/entity/Entity;)V",at=@At("HEAD"),cancellable=true)
    private void equalChartPush(Entity other,CallbackInfo ci) {
        var cart=(AbstractMinecart)(Object)this;
        var frame=PlanetCartTrack.frame(cart);
        if(frame==null || cart.getCollisionHandler()!=null
                || other instanceof AbstractMinecart otherCart && (frame==SurfaceFrame.TOP || !PlanetCartScope.stock(otherCart))) return;
        PlanetCartContact.push(cart,other,frame);
        ci.cancel();
    }

    @Inject(method="tick",at=@At("RETURN"))
    private void chartYaw(CallbackInfo ci) {
        if(nadir$cartFace!=null && nadir$cartFace!=SurfaceFrame.TOP && nadir$cartStart!=null) {
            var m=PlanetCartTrack.toLocal(nadir$cartFace,position().subtract(nadir$cartStart));
            float yaw=yRotO;
            if(m.horizontalDistanceSqr()>.001) {
                yaw=(float)Math.toDegrees(Math.atan2(-m.z,-m.x));
                // The model is bidirectional. Keep the same end facing forward on reversal.
                float change=Mth.wrapDegrees(yaw-yRotO);
                if(change>90)change-=180;
                if(change< -90)change+=180;
                yaw=yRotO+change;
            }
            setYRot(yaw);
        }
        nadir$cartFace=null; nadir$cartStart=null; nadir$cartRail=null;
    }

    @Override protected AABB makeBoundingBox() {
        var cart=(AbstractMinecart)(Object)this;
        var f=level()!=null?PlanetCartTrack.frame(cart):null;
        if(f==null || f==SurfaceFrame.TOP) return super.makeBoundingBox();
        return PlanetCartTrack.box(f,position(),getBbWidth(),getBbHeight());
    }
    @Override protected void positionRider(Entity passenger,Entity.MoveFunction move) {
        var cart=(AbstractMinecart)(Object)this;
        var f=PlanetCartTrack.frame(cart);
        if(f==null || f==SurfaceFrame.TOP){ super.positionRider(passenger,move); return; }
        var p=PlanetCartRider.seat(cart,passenger,f);
        move.accept(passenger,p.x,p.y,p.z);
    }
    @Inject(method="getDismountLocationForPassenger",at=@At("HEAD"),cancellable=true)
    private void leaveSurfaceCart(LivingEntity passenger,CallbackInfoReturnable<Vec3> result) {
        var cart=(AbstractMinecart)(Object)this;
        var f=PlanetCartTrack.frame(cart);
        if(f==null) return;
        var pos=PlanetCartRider.dismount(cart,passenger,f);
        if(pos!=null)result.setReturnValue(pos);
    }
}
