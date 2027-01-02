package lvjia.nadir.world.rail;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class PlanetCartRider {
    private PlanetCartRider() {}

    /** Sable applies the host's pose to the passenger's eye on return from positionRider.
     * Hand that path a PLOT position whose eye is already upright relative to the local rail. */
    public static Vec3 seat(AbstractMinecart cart, Entity passenger, SurfaceFrame frame) {
        var offset=cart.getPassengerRidingPosition(passenger).subtract(cart.position())
                .subtract(passenger.getVehicleAttachmentPoint(cart));
        double eye=passenger.getEyeHeight();
        return cart.position().add(PlanetCartTrack.toPlot(frame,offset.add(0,eye,0))).subtract(0,eye,0);
    }

    /** Real adjacent plot blocks, non-full floors and two-block headroom, not a world-Y teleport.
     * Return a physical position so Sable's dismount hook does not transform it a second time. */
    public static Vec3 dismount(AbstractMinecart cart, LivingEntity passenger, SurfaceFrame frame) {
        var body=Sable.HELPER.getContaining(cart);
        if(body==null) return null;
        var rail=PlanetCartTrack.at(cart,cart.position());
        var cell=rail!=null?rail.pos():cart.blockPosition();
        var level=cart.level();
        // Prefer the side of the train as vanilla does. Use chart directions, including on slopes.
        var p=PlanetCartTrack.toLocal(frame,cart.getDeltaMovement());
        var forward=Math.abs(p.x)>Math.abs(p.z)?(p.x>=0?Direction.EAST:Direction.WEST):(p.z>=0?Direction.SOUTH:Direction.NORTH);
        var right=forward.getClockWise();
        var left=right.getOpposite();
        for (var pose:passenger.getDismountPoses()) {
            var dim=passenger.getDimensions(pose);
            for(int h:new int[]{0,1,-1}) for(int[] d:new int[][]{{1,0},{-1,0},{1,-1},{-1,-1},{1,1},{-1,1},{0,-1},{0,1}}) {
                var landing=cell.relative(frame.toPlot(d[0]<0?left:right),Math.abs(d[0]))
                        .relative(frame.toPlot(forward),d[1]).relative(frame.up,h);
                var support=landing.relative(frame.down);
                BlockState state=level.getBlockState(support);
                var shape=state.getCollisionShape(level,support);
                if(shape.isEmpty()) continue;
                // Select the actual solid top under this sample, not the bounding box of the whole block.
                var c=Vec3.atCenterOf(support);
                double highest=Double.NEGATIVE_INFINITY;
                for (var b:shape.toAabbs()) {
                    var low=PlanetCartTrack.toLocal(frame,new Vec3(b.minX-.5,b.minY-.5,b.minZ-.5));
                    var high=PlanetCartTrack.toLocal(frame,new Vec3(b.maxX-.5,b.maxY-.5,b.maxZ-.5));
                    if(Math.min(low.x,high.x)<=0 && Math.max(low.x,high.x)>=0 && Math.min(low.z,high.z)<=0 && Math.max(low.z,high.z)>=0)
                        highest=Math.max(highest,Math.max(low.y,high.y));
                }
                if(!Double.isFinite(highest)) continue;
                var feet=c.add(frame.rotate(0,highest+1e-5,0));
                var box=PlanetCartTrack.box(frame,feet,dim.width(),dim.height());
                if (!level.noCollision(passenger,box)) continue;
                passenger.setPose(pose);
                return worldFeet(passenger,body,frame,feet);
            }
        }
        // No safe neighbor: as vanilla does, try the space above the cart instead of selecting
        // an embedded adjacent block. Do not force standing under a low ceiling.
        var feet=cart.position().add(frame.rotate(0,cart.getBbHeight()+.001,0));
        for(var pose:passenger.getDismountPoses()) {
            var dim=passenger.getDimensions(pose);
            if(level.noCollision(passenger,PlanetCartTrack.box(frame,feet,dim.width(),dim.height()))) {
                passenger.setPose(pose);
                break;
            }
        }
        return worldFeet(passenger,body,frame,feet);
    }
    private static Vec3 worldFeet(LivingEntity passenger,dev.ryanhcode.sable.sublevel.SubLevel body,SurfaceFrame frame,Vec3 feet) {
        // The surface walker stores the player's rounded foot center minus world Y * RADIUS.
        if(passenger instanceof Player) return body.logicalPose().transformPosition(feet.add(frame.rotate(0,SurfaceWalker.RADIUS,0)))
                .subtract(0,SurfaceWalker.RADIUS,0);
        return body.logicalPose().transformPosition(feet);
    }
}
