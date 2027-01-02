package lvjia.nadir.world;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.Vec3;

/** Called by local HALF/FACING block implementations only. Do not change placement
 * contexts globally: e.g. a piston, pipe, or player-aimed log has a real plot axis. */
public final class SurfacePlacement {
    private SurfacePlacement() {}
    public static Vec3 localHit(BlockPlaceContext ctx, Vec3 hit) {
        var pos=ctx.getClickedPos();
        var f=SurfaceFrame.at(ctx.getLevel(),pos);
        if(f==SurfaceFrame.TOP) return hit;
        var center = Vec3.atCenterOf(pos);
        var d = hit.subtract(center);
        return center.add(dot(d, f.east), dot(d, f.up), dot(d, f.south));
    }
    private static double dot(Vec3 v, Direction axis) {
        return v.get(axis.getAxis()) * axis.getAxisDirection().getStep();
    }

    public static Direction[] localDirections(BlockPlaceContext ctx, Direction[] plotDirections) {
        var f = SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos());
        if (f == SurfaceFrame.TOP) return plotDirections;
        var local = plotDirections.clone();
        for (int i=0; i<local.length; i++) local[i] = f.toLocal(local[i]);
        return local;
    }

    public static Direction horizontal(BlockPlaceContext ctx, Direction original) {
        var f=SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos());
        return f==SurfaceFrame.TOP ? original : horizontalOnPlot(ctx, original, f);
    }

    /** A top-face planet plot can itself be rotated in world space. */
    public static Direction horizontalOnPlot(BlockPlaceContext ctx, Direction original, SurfaceFrame f) {
        if (f==null || ctx.getPlayer()==null) return original;
        var tangent=tangent(ctx,f);
        if(tangent==null) return original;
        double x=tangent.x,z=tangent.z;
        if(Math.abs(x)+Math.abs(z)<1e-6) return Direction.NORTH;
        return Math.abs(x)>Math.abs(z)?(x>0?Direction.EAST:Direction.WEST):(z>0?Direction.SOUTH:Direction.NORTH);
    }

    public static float yaw(BlockPlaceContext ctx,float original) {
        if(SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos())==SurfaceFrame.TOP || ctx.getPlayer()==null)
            return original;
        var v=tangent(ctx,SurfaceFrame.at(ctx.getLevel(),ctx.getClickedPos()));
        if (v==null) return original;
        if (Math.abs(v.x)+Math.abs(v.z)<1e-6) return 180;
        return (float)Math.toDegrees(Math.atan2(-v.x,v.z));
    }

    private static Vec3 tangent(BlockPlaceContext ctx,SurfaceFrame f) {
        // Project the world look onto this plot's tangent plane, including
        // the pitch component (plot Y may be a horizontal face direction).
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(ctx.getLevel(),ctx.getClickedPos());
        if(body==null) return null;
        var look=ctx.getPlayer().getLookAngle();
        var vec=body.logicalPose().orientation().transformInverse(new org.joml.Vector3d(look.x,look.y,look.z));
        double x=f.east.getAxis().choose(vec.x,vec.y,vec.z)*f.east.getAxisDirection().getStep();
        double z=f.south.getAxis().choose(vec.x,vec.y,vec.z)*f.south.getAxisDirection().getStep();
        return new Vec3(x,0,z);
    }
}
