package lvjia.nadir.world.rail;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanetCartTrackTest {
    private static final BlockPos FAR_PLOT=new BlockPos(-19_800_000,117,23_145_009);

    @Test void allTenRailShapesKeepTheirHeightAndHandednessOnSixFaces() {
        for (var f:SurfaceFrame.values()) for(var s:RailShape.values()) {
            var track=new PlanetCartTrack(FAR_PLOT,f,null,s);
            for(double i:new double[]{0,.05,.25,.5,.75,.95,1}) {
                // Endpoints and heights computed from the vanilla rail names, not the production port table.
                var sample=switch(s) {
                    case EAST_WEST -> new Vec3(i,.0625,.5);
                    case NORTH_SOUTH -> new Vec3(.5,.0625,i);
                    case ASCENDING_EAST -> new Vec3(i,.0625+i,.5);
                    case ASCENDING_WEST -> new Vec3(i,1.0625-i,.5);
                    case ASCENDING_NORTH -> new Vec3(.5,1.0625-i,i);
                    case ASCENDING_SOUTH -> new Vec3(.5,.0625+i,i);
                    case NORTH_WEST -> new Vec3(.5*(1-i),.0625,.5*i);
                    case NORTH_EAST -> new Vec3(.5+.5*i,.0625,.5*i);
                    case SOUTH_WEST -> new Vec3(.5*(1-i),.0625,1-.5*i);
                    case SOUTH_EAST -> new Vec3(.5+.5*i,.0625,1-.5*i);
                };
                var expected=Vec3.atCenterOf(FAR_PLOT).add(f.rotate(sample.x-.5,sample.y-.5,sample.z-.5));
                // Vertical errors must snap back without moving the cart to world up or the wrong slope.
                var perturb=f.rotate(0,3,0).add(track.tangent().cross(f.rotate(0,1,0)).normalize().scale(.0625));
                var p=track.projection(expected.add(perturb));
                assertEquals(0,p.distanceTo(expected),1e-8,f+" "+s+" "+i);
                assertEquals(0,track.local(expected).distanceTo(sample),1e-8);
            }
            assertEquals(1,track.tangent().length(),1e-10);
            assertEquals(s.isAscending()?Math.sqrt(.5):0,
                    Math.abs(PlanetCartTrack.toLocal(f,track.tangent()).y),1e-10);
        }
    }

    @Test void cartHitboxStartsAtTheRailAndExtendsOutwardNotUpward() {
        var anchor=Vec3.atCenterOf(FAR_PLOT);
        for(var face:SurfaceFrame.values()) {
            var box=PlanetCartTrack.box(face,anchor,.98,.7);
            assertEquals(0,box.getCenter().distanceTo(anchor.add(face.rotate(0,.35,0))),1e-8);
            assertEquals(.7,box.max(face.up.getAxis())-box.min(face.up.getAxis()),1e-8);
            assertEquals(.98,box.max(face.east.getAxis())-box.min(face.east.getAxis()),1e-8);
            assertEquals(.98,box.max(face.south.getAxis())-box.min(face.south.getAxis()),1e-8);
        }
    }
}
