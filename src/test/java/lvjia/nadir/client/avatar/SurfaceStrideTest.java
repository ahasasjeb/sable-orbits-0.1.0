package lvjia.nadir.client.avatar;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceStrideTest {
    private static final double E = 1e-8;
    @Test void allSixSidesUseTheResolvedTangentialStepOnly() {
        for (int axis = 0; axis < 3; axis++) for (int side : new int[]{-1,1}) {
            var up = new Vector3d().setComponent(axis, side);
            var ahead = new Vector3d().setComponent((axis+1)%3,1);
            var gait = new SurfaceStride();
            var p = new Vector3d(up).mul(23);
            assertEquals(0, gait.sample(p, up, ahead, false), E);
            assertEquals(.18, gait.sample(p.fma(.18,ahead).fma(.4,up), up, ahead, false), E);
            assertEquals(0, gait.sample(p.fma(.4,up), up, ahead, false), E);
            assertEquals(1, gait.orientation(.5F).transform(new Vector3d(0,1,0)).dot(up), E);
            assertEquals(1, gait.orientation(1).transform(new Vector3d(0,0,1)).dot(ahead), E);
            assertEquals(.18, gait.sample(p.fma(-.18,ahead), up, ahead, false), E);
            assertEquals(1, gait.orientation(1).transform(new Vector3d(0,0,1)).dot(ahead), E);
        }
    }
    @Test void meshGateChecksTheContactSideOfPositiveAndNegativeSectionBoundaries() {
        var core = new net.minecraft.core.BlockPos(-33, 19, 47);
        for (int axis = 0; axis < 3; axis++) for (int side : new int[]{-1, 1}) {
            for (int boundary : new int[]{-32, 0, 48}) {
                var up = new Vector3d().setComponent(axis, side);
                var world = new Vector3d(1, 2, 3).setComponent(axis, boundary + side * .3);
                var relative = new Vector3d(world).sub(core.getX()+.5, core.getY()+.5, core.getZ()+.5);
                long foot = PlayerSurfaceGait.sectionAt(core, relative, up, 0);
                long contact = PlayerSurfaceGait.sectionAt(core, relative, up, .31);
                assertNotEquals(foot, contact);
                var block = net.minecraft.core.BlockPos.containing(world.x-.31*up.x, world.y-.31*up.y, world.z-.31*up.z);
                assertEquals(net.minecraft.core.SectionPos.asLong(block), contact);
            }
        }
    }

    @Test void noTeleportStrideOrPoleSingularityAndTorsoIsCarriedThroughRidge() {
        var g = new SurfaceStride();
        var up = new Vector3d(0,1,0); var look = new Vector3d(0,0,1); var p = new Vector3d();
        g.sample(p,up,look,false);
        for(int i=1; i<=50;i++){
            var q = new Quaterniond().rotationZ(i*Math.PI/100);
            var u = q.transform(new Vector3d(up));
            assertEquals(0,g.sample(p, u, u, false), E);
            assertEquals(1,g.orientation(1).transform(new Vector3d(0,1,0)).dot(u), E);
            assertEquals(1,g.orientation(1).transform(new Vector3d(0,0,1)).dot(look), E);
        }
        assertEquals(0,g.sample(p.add(0,0,64), up, look, false),E);
        g.reset();
        assertEquals(0,g.sample(p,up,up,false),E);
        assertTrue(g.orientation(1).isFinite());
    }
}
