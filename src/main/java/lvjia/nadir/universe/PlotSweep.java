package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Near pairs only. Read actual, loaded plot shapes in the obstacle frame; neither a planet's
 * cloud deck, an empty ship bounding box, nor a wholly mined tunnel is a solid collision. */
final class PlotSweep {
    private final ServerSubLevel craft, obstacle;
    private final Vector3d offset, displacement, spinA, spinB;
    private final Vector3d xAxis=new Vector3d(), yAxis=new Vector3d(), zAxis=new Vector3d();
    private final Vector3d hx=new Vector3d(), hy=new Vector3d(), hz=new Vector3d(), centre=new Vector3d();
    private final Vector3d travel=new Vector3d(), base=new Vector3d(), normal=new Vector3d(), bestNormal=new Vector3d();
    private final SweptBoxes sweep = new SweptBoxes();
    private final Reader target;
    private final Quaterniond qa = new Quaterniond(), qb = new Quaterniond();
    private final double dt;
    private double earliest=1, t0, span;

    PlotSweep(ServerSubLevel craft, ServerSubLevel obstacle, Vector3d relativeOrigin, Vector3d relativeVelocity,
              PhysicsPipeline physics, double dt) {
        this.craft=craft; this.obstacle=obstacle; this.dt=dt;
        offset=new Vector3d(relativeOrigin); displacement=new Vector3d(relativeVelocity).mul(dt);
        spinA=physics.getAngularVelocity(craft,new Vector3d());
        spinB=physics.getAngularVelocity(obstacle,new Vector3d());
        target=new Reader(obstacle.getPlot());
    }

    double first(Vector3d result) {
        // Split the narrow phase only, never the simulation clock. Freeze orientation at each
        // slice's midpoint. Typical unpowered plots rotate much less than a tenth-block per step.
        double turn = dt * (spinA.length()*SatelliteContactGuard.radius(craft)
                + spinB.length()*SatelliteContactGuard.radius(obstacle));
        int n = Math.clamp((int)Math.ceil(Math.max(displacement.length()/4, turn/.08)), 1, 128);
        var pa=craft.logicalPose(); var pb=obstacle.logicalPose();
        var scale=pb.scale();
        if (!(scale.x>0 && scale.y>0 && scale.z>0)) return 1;
        var source = new Reader(craft.getPlot());
        for (int s=0; s<n && (t0=(double)s/n)<earliest; s++) {
            span=1.0/n;
            double mid=dt*(t0+.5*span);
            qa.set(pa.orientation()).integrate(mid,spinA.x,spinA.y,spinA.z);
            qb.set(pb.orientation()).integrate(mid,spinB.x,spinB.y,spinB.z);
            qb.transformInverse(base.set(offset).fma(t0,displacement)).div(scale).add(pb.rotationPoint());
            qb.transformInverse(travel.set(displacement).mul(span)).div(scale);
            basis(xAxis.set(pa.scale().x,0,0),scale);
            basis(yAxis.set(0,pa.scale().y,0),scale);
            basis(zAxis.set(0,0,pa.scale().z),scale);
            var bounds=craft.getPlot().getBoundingBox();
            // Iterate only resident, nonempty sections, including player-attached payload.
            for (var holder: craft.getPlot().getLoadedChunks()) {
                var chunk=holder.getChunk();
                int x0=Math.max(bounds.minX(),chunk.getPos().getMinBlockX()), x1=Math.min(bounds.maxX(),chunk.getPos().getMaxBlockX());
                int z0=Math.max(bounds.minZ(),chunk.getPos().getMinBlockZ()), z1=Math.min(bounds.maxZ(),chunk.getPos().getMaxBlockZ());
                var sections=chunk.getSections();
                for (int k=0;k<sections.length;k++) {
                    var section=sections[k]; if (section.hasOnlyAir()) continue;
                    int sy=chunk.getSectionYFromSectionIndex(k)<<4;
                    int y0=Math.max(bounds.minY(),sy), y1=Math.min(bounds.maxY(),sy+15);
                    for (int y=y0;y<=y1;y++) for(int z=z0;z<=z1;z++) for(int x=x0;x<=x1;x++) {
                        var state=section.getBlockState(x&15,y&15,z&15);
                        if (state.isAir()) continue;
                        for (var box:state.getCollisionShape(chunk,source.pos.set(x,y,z)).toAabbs())
                            cast(x,y,z,box);
                    }
                }
            }
        }
        if (earliest<1) result.set(bestNormal);
        return earliest;
    }

    private void basis(Vector3d v, Vector3d scale) { qa.transform(v); qb.transformInverse(v).div(scale); }
    private void cast(int x, int y, int z, AABB box) {
        var pivot=craft.logicalPose().rotationPoint();
        centre.set(base).fma(x + .5*(box.minX+box.maxX)-pivot.x,xAxis)
                .fma(y + .5*(box.minY+box.maxY)-pivot.y,yAxis)
                .fma(z + .5*(box.minZ+box.maxZ)-pivot.z,zAxis);
        hx.set(xAxis).mul(.5*box.getXsize()); hy.set(yAxis).mul(.5*box.getYsize()); hz.set(zAxis).mul(.5*box.getZsize());
        double ex=Math.abs(hx.x)+Math.abs(hy.x)+Math.abs(hz.x), ey=Math.abs(hx.y)+Math.abs(hy.y)+Math.abs(hz.y),
                ez=Math.abs(hx.z)+Math.abs(hy.z)+Math.abs(hz.z);
        var bounds=obstacle.getPlot().getBoundingBox();
        // A cell's own shape may protrude into its neighbours (e.g. a fence).
        int x0=Math.max(bounds.minX(),(int)Math.floor(centre.x-ex+Math.min(0,travel.x))-1);
        int y0=Math.max(bounds.minY(),(int)Math.floor(centre.y-ey+Math.min(0,travel.y))-1);
        int z0=Math.max(bounds.minZ(),(int)Math.floor(centre.z-ez+Math.min(0,travel.z))-1);
        int x1=Math.min(bounds.maxX(),(int)Math.floor(centre.x+ex+Math.max(0,travel.x))+1);
        int y1=Math.min(bounds.maxY(),(int)Math.floor(centre.y+ey+Math.max(0,travel.y))+1);
        int z1=Math.min(bounds.maxZ(),(int)Math.floor(centre.z+ez+Math.max(0,travel.z))+1);
        if (x0>x1 || y0>y1 || z0>z1) return;
        sweep.frame(hx,hy,hz,travel);
        for (int px=x0;px<=x1;px++) for(int pz=z0;pz<=z1;pz++){
            var chunk=target.at(px,pz); if(chunk==null) continue;
            for(int py=y0;py<=y1;py++){
                var state=chunk.getBlockState(target.pos.set(px,py,pz));
                if(state.isAir()) continue;
                for(var b:state.getCollisionShape(chunk,target.pos).toAabbs()){
                    double fraction=sweep.hit(centre.x-(px+.5*(b.minX+b.maxX)),centre.y-(py+.5*(b.minY+b.maxY)),
                            centre.z-(pz+.5*(b.minZ+b.maxZ)),.5*b.getXsize(),.5*b.getYsize(),.5*b.getZsize(),
                            Math.min(1,(earliest-t0)/span),normal);
                    double t=t0+fraction*span;
                    if (t<earliest) {
                        earliest=t;
                        qb.transform(bestNormal.set(normal).div(obstacle.logicalPose().scale())).normalize();
                    }
                }
            }
        }
    }

    private static final class Reader {
        final LevelPlot plot;
        final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
        int lastX=Integer.MIN_VALUE,lastZ;
        LevelChunk chunk;
        Reader(LevelPlot plot) {this.plot=plot;}
        LevelChunk at(int x,int z){
            x>>=4; z>>=4;
            if (x!=lastX || z!=lastZ) {
                lastX=x;lastZ=z;
                chunk=plot.getChunk(plot.toLocal(new ChunkPos(x,z)));
            }
            return chunk;
        }
    }
}
