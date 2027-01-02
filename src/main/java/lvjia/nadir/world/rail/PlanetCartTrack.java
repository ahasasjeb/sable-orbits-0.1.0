package lvjia.nadir.world.rail;

import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Vanilla carts live IN Sable plots. All positions here are plot positions, never world positions.
 * RailShape names describe the unfolded rail. A curve is the usual straight chord between its ports. */
public record PlanetCartTrack(BlockPos pos, SurfaceFrame frame, BlockState state, RailShape shape) {
    public static SurfaceFrame frame(AbstractMinecart cart) {
        if (!PlanetCartScope.stock(cart)) return null;
        var cell=cart.blockPosition();
        var surface=PlanetAtlas.frame(cart.level(),cell);
        return surface!=null && !PlanetCartScope.hasForeignRail(cart.level(),cell,surface)?surface:null;
    }

    public static PlanetCartTrack at(AbstractMinecart cart, Vec3 plotPosition) {
        if (!PlanetCartScope.stock(cart)) return null;
        var cell=BlockPos.containing(plotPosition);
        var face=PlanetAtlas.frame(cart.level(),cell);
        return face == null ? null : at(cart,cell,face);
    }

    static PlanetCartTrack at(AbstractMinecart cart, BlockPos cell, SurfaceFrame face) {
        // Just like vanilla, the upper end of a slope can lie inside the cell above.
        // A neighboring cube face is NOT a continuation of this rail chart.
        var below=cell.relative(face.down);
        var state=cart.level().getBlockState(below);
        if (BaseRailBlock.isRail(state) && PlanetAtlas.frame(cart.level(),below)==face)
            return track(cart,below,face,state);
        state=cart.level().getBlockState(cell);
        return BaseRailBlock.isRail(state) && PlanetAtlas.frame(cart.level(),cell)==face
                ? track(cart,cell,face,state) : null;
    }

    private static PlanetCartTrack track(AbstractMinecart cart, BlockPos cell, SurfaceFrame frame, BlockState state) {
        if (!PlanetCartScope.stockRail(state)) return null;
        return new PlanetCartTrack(cell,frame,state,((BaseRailBlock)state.getBlock()).getRailDirection(state,cart.level(),cell,cart));
    }

    // Vanilla's rail centerline: end heights above the support are 1/16 and (for slopes) 17/16.
    public record Ports(Direction a, Direction b, Direction high) {
        Vec3 end(Direction d) { return new Vec3(.5+d.getStepX()*.5, .0625+(d==high?1:0), .5+d.getStepZ()*.5); }
        public Vec3 along() { return end(b).subtract(end(a)); }
        Vec3 project(Vec3 p) {
            var a0=end(a); var axis=along();
            double t=((p.x-a0.x)*axis.x+(p.z-a0.z)*axis.z)/axis.horizontalDistanceSqr();
            return a0.add(axis.scale(t));
        }
    }
    private static final Ports[] PORTS=new Ports[RailShape.values().length];
    static {
        for (var shape:RailShape.values()) PORTS[shape.ordinal()]=switch(shape) {
            case NORTH_SOUTH -> new Ports(Direction.NORTH,Direction.SOUTH,null);
            case EAST_WEST -> new Ports(Direction.WEST,Direction.EAST,null);
            case ASCENDING_EAST -> new Ports(Direction.WEST,Direction.EAST,Direction.EAST);
            case ASCENDING_WEST -> new Ports(Direction.WEST,Direction.EAST,Direction.WEST);
            case ASCENDING_NORTH -> new Ports(Direction.NORTH,Direction.SOUTH,Direction.NORTH);
            case ASCENDING_SOUTH -> new Ports(Direction.NORTH,Direction.SOUTH,Direction.SOUTH);
            case SOUTH_EAST -> new Ports(Direction.SOUTH,Direction.EAST,null);
            case SOUTH_WEST -> new Ports(Direction.SOUTH,Direction.WEST,null);
            case NORTH_EAST -> new Ports(Direction.NORTH,Direction.EAST,null);
            case NORTH_WEST -> new Ports(Direction.NORTH,Direction.WEST,null);
        };
    }
    static Ports ports(RailShape shape) { return PORTS[shape.ordinal()]; }
    public Ports ports() { return ports(shape); }
    public Vec3 tangent() { return toPlot(frame,ports().along().normalize()); }
    public Vec3 projection(Vec3 position) { return plot(ports().project(local(position))); }
    public Vec3 local(Vec3 point) { return toLocal(frame,point.subtract(Vec3.atCenterOf(pos))).add(.5,.5,.5); }
    public Vec3 plot(Vec3 point) { return Vec3.atCenterOf(pos).add(frame.rotate(point.x-.5,point.y-.5,point.z-.5)); }
    public static Vec3 toPlot(SurfaceFrame frame, Vec3 v) { return frame.rotate(v.x,v.y,v.z); }
    public static Vec3 toLocal(SurfaceFrame frame, Vec3 v) {
        return new Vec3(component(frame.east,v),component(frame.up,v),component(frame.south,v));
    }
    private static double component(Direction d, Vec3 v) { return v.get(d.getAxis())*d.getAxisDirection().getStep(); }
    public static AABB box(SurfaceFrame f, Vec3 feet, double width, double height) {
        double w=width*.5;
        return new AABB(feet.add(f.rotate(-w,0,-w)),feet.add(f.rotate(w,height,w)));
    }
}
