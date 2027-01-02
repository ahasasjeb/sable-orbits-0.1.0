package lvjia.nadir.client.rail;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MinecartViewTest {
    @Test void bothEndsOfAllGradesAndCurvesHaveTheSameUprightTrackLine() {
        var directions = new Vec3[]{new Vec3(1,0,0),new Vec3(0,0,1),new Vec3(1,1,0),
                new Vec3(-1,1,0),new Vec3(0,1,1),new Vec3(0,1,-1),new Vec3(1,0,1),new Vec3(1,0,-1)};
        for(var face:SurfaceFrame.values())for(var d:directions)for(float serverYaw:new float[]{45,135,-90,-15}) {
            var sample=MinecartView.aligned(face,Vec3.ZERO,d,serverYaw);
            var world=new Quaterniond(MinecartView.basis(face)).rotateY(Math.toRadians(sample.yaw())).rotateZ(Math.toRadians(sample.bank()));
            var track=face.rotate(d.x,d.y,d.z).normalize();
            assertEquals(1,Math.abs(world.transform(new Vector3d(1,0,0)).dot(track.x,track.y,track.z)),1e-7);
            assertTrue(world.transform(new Vector3d(0,1,0)).dot(new Vector3d(face.up.step()))>.706,
                    "Reversing an asymmetric payload must not turn the roof towards the track");
        }
    }
}
