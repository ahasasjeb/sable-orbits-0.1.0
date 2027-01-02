package lvjia.nadir.world.motion;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceThrowsTest {
    private static void near(Vec3 expected, Vec3 actual) { assertEquals(0,expected.distanceTo(actual),1e-8); }

    @Test void noBiasPreservesWorldLookAndBiasMatchesOriginalOnTop() {
        var up=new Vec3(0,1,0);
        for(float pitch:new float[]{-90,-60,0,35,89,90}) for(float yaw:new float[]{-180,0,45,150}) {
            var look=Vec3.directionFromRotation(pitch,yaw);
            assertSame(look,SurfaceThrows.loft(look,up,0));
            var raised=SurfaceThrows.loft(look.normalize(),up,-20);
            assertEquals(-Math.sin(Math.toRadians(pitch-20)),raised.y,.00015);
            assertEquals(look.x,raised.x,.00015);
            assertEquals(look.z,raised.z,.00015);
        }
    }
    @Test void launchBasisDoesNotPreferWorldUpEvenOnBackAndMovingTilt() {
        for(var d:Direction.values()) {
            var up=Vec3.atLowerCornerOf(d.getNormal()).xRot(.34F).zRot(-.5F).normalize();
            var tangent=up.cross(new Vec3(1,2,3)).normalize();
            var motion=tangent.scale(.3).add(up.scale(.4));
            near(tangent.scale(.3),SurfaceThrows.inherited(motion,up,true));
            near(motion,SurfaceThrows.inherited(motion,up,false));
            var raised=SurfaceThrows.loft(tangent,up,-20);
            near(tangent.add(up.scale(Math.sin(Math.toRadians(20)))),raised);
            var polar=SurfaceThrows.loft(up,up,-20);
            assertTrue(Double.isFinite(polar.lengthSqr()));
        }
    }
    @Test void walkingAcrossAThreeFaceSeamDoesNotSnapTheLoftOrInheritedMotion() {
        var look=new Vec3(.21,-.93,.31).normalize(); var walk=new Vec3(.1,-.17,.23);
        Vec3 last=null;
        // The walker's own smooth six-face normal, not an axis chosen for this test.
        for(int i=-75;i<=75;i++) {
            double t=i*.01;
            var normal=lvjia.nadir.world.PlanetAtlas.up(new org.joml.Vector3d(62+t,62-t,62));
            var up=new Vec3(normal.x,normal.y,normal.z);
            var aim=SurfaceThrows.loft(look,up,-20);
            assertEquals(0,SurfaceThrows.inherited(walk,up,true).dot(up),1e-12);
            assertTrue(Double.isFinite(aim.lengthSqr()));
            if(last!=null)assertTrue(aim.distanceTo(last)<.035);
            last=aim;
        }
    }
}
