package lvjia.nadir.world.rail;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.phys.Vec3;

/** The cart stays a real retained entity. Vanilla Entity.move sweeps its real plot collision box;
 * only the input/output axes of the 1.21 rail rules change. Never add the planet's velocity. */
public final class PlanetCartDrive {
    private PlanetCartDrive() {}
    public interface Motor { void nadir$alignMotor(Vec3 localSpeed); }
    public interface Access {
        void nadir$slowInRailFrame();
    }

    public static void rail(AbstractMinecart cart, PlanetCartTrack rail) {
        var frame=rail.frame();
        var block=(BaseRailBlock)rail.state().getBlock();
        var ports=rail.ports();
        var shape=rail.shape();
        var level=cart.level();
        var v=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement());
        var start=ports.project(rail.local(cart.position()));
        boolean functions=cart.shouldDoRailFunctions();
        boolean poweredRail=block instanceof PoweredRailBlock p && !p.isActivatorRail();
        boolean powered=poweredRail && rail.state().getValue(PoweredRailBlock.POWERED);
        boolean brake=functions && poweredRail && !powered;
        cart.resetFallDistance();
        if (ports.high()!=null) {
            double slope=cart.getSlopeAdjustment()*(cart.isInWater()?.2:1);
            v=v.add(-ports.high().getStepX()*slope,0,-ports.high().getStepZ()*slope);
        }
        var axis=ports.along().multiply(1,0,1).normalize();
        double speed=Math.min(2,v.horizontalDistance());
        v=axis.scale(v.dot(axis)<0?-speed:speed);
        if (cart.getFirstPassenger() instanceof Player rider && speed<.1) {
            var host=Sable.HELPER.getContaining(cart);
            if (host!=null) {
                var input=PlanetCartTrack.toLocal(frame,host.logicalPose().transformNormalInverse(rider.getDeltaMovement()));
                if (input.horizontalDistanceSqr()>1e-4) {
                    v=v.add(input.x*.1,0,input.z*.1);
                    brake=false;
                }
            }
        }
        if (brake) v=v.horizontalDistance()<.03 ? Vec3.ZERO : v.scale(.5);
        // Vanilla rises to the high endpoint before the collision sweep, then samples the
        // actual slope. Otherwise the vertical face of the higher support blocks the axle.
        cart.setPos(rail.plot(new Vec3(start.x,shape.isAscending()?1:0,start.z)));
        cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,v));
        double cap=Math.min(cart.getCurrentCartSpeedCapOnRail(),block.getRailMaxSpeed(rail.state(),level,rail.pos(),cart));
        double loaded=cart.isVehicle()?.75:1;
        var step=new Vec3(Mth.clamp(v.x*loaded,-cap,cap),0,Mth.clamp(v.z*loaded,-cap,cap));
        var before=cart.position();
        cart.move(MoverType.SELF,PlanetCartTrack.toPlot(frame,step));
        var actual=PlanetCartTrack.toLocal(frame,cart.position().subtract(before));
        if (Math.abs(step.x-actual.x)>1e-6 || Math.abs(step.z-actual.z)>1e-6) {
            v=new Vec3(Math.abs(step.x-actual.x)>1e-6?0:v.x,0,Math.abs(step.z-actual.z)>1e-6?0:v.z);
        }

        // Preserve subtype-specific drag: a full chest cart and an empty one do not coast
        // the same distance. Furnace carts maintain their normal two-component motor in rail axes.
        cart.setDeltaMovement(v);
        try { ((Access)cart).nadir$slowInRailFrame(); }
        finally { cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,cart.getDeltaMovement())); }
        v=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement());
        // Lower a downhill exit before looking up its neighbor (vanilla has the same step).
        var p=rail.local(cart.position());
        int x=Mth.floor(p.x), z=Mth.floor(p.z);
        if (shape.isAscending()) {
            var low=ports.high().getOpposite();
            if (x==low.getStepX() && z==low.getStepZ()) cart.setPos(cart.position().add(frame.rotate(0,-1,0)));
        }
        // For flipped plot axes, a sample exactly on an integer boundary belongs to
        // the cell ahead in positive chart coordinates, not the positive STORAGE axis.
        var sample=rail.local(cart.position());
        var cell=frame.offset(rail.pos(),Mth.floor(sample.x),Mth.floor(sample.y),Mth.floor(sample.z));
        var next=PlanetCartTrack.at(cart,cell,frame);
        if (next!=null) {
            var here=cart.position();
            var surface=next.projection(here);
            // Vanilla moves along the old chord until the next tick, sampling just the neighbor height now.
            double h=rail.local(surface).y;
            cart.setPos(rail.plot(new Vec3(sample.x,h,sample.z)));
            double horizontal=v.horizontalDistance();
            if (horizontal>0) v=v.scale((horizontal+(start.y-h)*.05)/horizontal);
        }
        if (x!=0 || z!=0) {
            double horizontal=v.horizontalDistance();
            v=new Vec3(x*horizontal,0,z*horizontal);
        }
        cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,v));
        if (functions) block.onMinecartPass(rail.state(),level,rail.pos(),cart);
        if (functions && powered) {
            v=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement());
            double n=v.horizontalDistance();
            if (n>.01) v=v.add(v.x*.06/n,0,v.z*.06/n);
            else if (!shape.isAscending() && ports.a()==ports.b().getOpposite()) {
                var push=conductor(cart,rail,ports.a())?ports.b() : conductor(cart,rail,ports.b())?ports.a():null;
                if (push!=null) v=new Vec3(push.getStepX()*.02,0,push.getStepZ()*.02);
            }
            cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,v));
        }
        if(cart instanceof Motor motor) motor.nadir$alignMotor(PlanetCartTrack.toLocal(frame,cart.getDeltaMovement()));
    }

    private static boolean conductor(AbstractMinecart cart, PlanetCartTrack rail, Direction d) {
        var p=rail.pos().relative(rail.frame().toPlot(d));
        return cart.level().getBlockState(p).isRedstoneConductor(cart.level(),p);
    }

    /** Derail into the same plot. No global -Y pull through a wall or toward a different face. */
    public static void off(AbstractMinecart cart, SurfaceFrame frame, double g) {
        var v=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement()).add(0,-g,0);
        double cap=cart.getMaxSpeedAirLateral();
        v=new Vec3(Mth.clamp(v.x,-cap,cap),v.y,Mth.clamp(v.z,-cap,cap));
        if (cart.onGround()) v=v.scale(.5);
        var old=cart.position();
        cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,v));
        cart.move(MoverType.SELF,cart.getDeltaMovement());
        var moved=PlanetCartTrack.toLocal(frame,cart.position().subtract(old));
        boolean ground=v.y<0 && moved.y>v.y+1e-6;
        cart.setOnGround(ground);
        cart.verticalCollisionBelow=ground;
        cart.verticalCollision=Math.abs(v.y-moved.y)>1e-6;
        cart.horizontalCollision=Math.abs(v.x-moved.x)>1e-6 || Math.abs(v.z-moved.z)>1e-6;
        if (ground) cart.resetFallDistance();
        var clipped=new Vec3(Math.abs(v.x-moved.x)>1e-6?0:v.x,Math.abs(v.y-moved.y)>1e-6?0:v.y,
                Math.abs(v.z-moved.z)>1e-6?0:v.z);
        cart.setDeltaMovement(PlanetCartTrack.toPlot(frame,ground?clipped:clipped.scale(cart.getDragAir())));
    }
}
