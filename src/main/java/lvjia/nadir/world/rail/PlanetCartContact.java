package lvjia.nadir.world.rail;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;

/** Vanilla's cart-to-cart exchange in the local tangent plane. Other entities can be
 * physically beside the cart even though their stored coordinates are millions of blocks apart. */
public final class PlanetCartContact {
    private PlanetCartContact() {}
    public static void push(AbstractMinecart cart, Entity other, SurfaceFrame frame) {
        if(cart.level().isClientSide || cart.noPhysics || other.noPhysics || cart.hasPassenger(other) || other==cart) return;
        var host=Sable.HELPER.getContaining(cart);
        var otherHost=Sable.HELPER.getContaining(other);
        if(host==null || otherHost!=null && otherHost!=host) return;
        var point=other.position();
        if(otherHost==null) point=host.logicalPose().transformPositionInverse(point);
        var gap=PlanetCartTrack.toLocal(frame,point.subtract(cart.position())).multiply(1,0,1);
        double dist=gap.length();
        if(dist<.01 || dist>2.5) return;
        var normal=gap.scale(1/dist);
        var impulse=normal.scale(.05*Math.min(1,1/dist));
        if(other instanceof AbstractMinecart b) {
            if(otherHost!=host) return; // A separate world's rails need their own contact solver.
            var rail=PlanetCartTrack.at(cart,cart.position());
            var axis=rail==null?new Vec3(Math.cos(Math.toRadians(cart.getYRot())),0,Math.sin(Math.toRadians(cart.getYRot()))):
                    rail.ports().along().multiply(1,0,1).normalize();
            if(Math.abs(axis.dot(normal))<.8) return;
            var aV=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement());
            var bV=PlanetCartTrack.toLocal(frame,b.getDeltaMovement());
            if(b.isPoweredCart() && !cart.isPoweredCart()) {
                apply(cart,frame,aV,.2,bV.subtract(impulse));
                apply(b,frame,bV,.95,Vec3.ZERO);
            } else if(cart.isPoweredCart() && !b.isPoweredCart()) {
                apply(cart,frame,aV,.95,Vec3.ZERO);
                apply(b,frame,bV,.2,aV.add(impulse));
            } else {
                var avg=aV.add(bV).scale(.5);
                apply(cart,frame,aV,.2,avg.subtract(impulse));
                apply(b,frame,bV,.2,avg.add(impulse));
            }
        } else {
            var plotImpulse=PlanetCartTrack.toPlot(frame,impulse);
            cart.push(plotImpulse.scale(-1));
            other.push((otherHost==null?host.logicalPose().transformNormal(plotImpulse):plotImpulse).scale(.25));
        }
    }
    private static void apply(AbstractMinecart cart,SurfaceFrame f,Vec3 own,double drag,Vec3 impulse) {
        cart.setDeltaMovement(PlanetCartTrack.toPlot(f,own.multiply(drag,1,drag)));
        if(impulse!=Vec3.ZERO)cart.push(PlanetCartTrack.toPlot(f,impulse.multiply(1,0,1)));
    }
}
