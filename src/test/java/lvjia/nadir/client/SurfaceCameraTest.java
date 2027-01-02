package lvjia.nadir.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceCameraTest {
    @Test void crouchChangesOnlyLocalHeight() {
        var foot = new Vec3(1_234_567.125, -120, -6);
        for (var up : new Vec3[]{new Vec3(0,1,0), new Vec3(0,-1,0), new Vec3(1,0,0),
                new Vec3(-1,0,0), new Vec3(0,0,1), new Vec3(0,0,-1), new Vec3(1,1,-1).normalize()}) {
            var frame = new SurfaceCamera(foot, up);
            assertTrue(frame.eye(1.62).subtract(frame.eye(1.41)).distanceTo(up.scale(.21)) < 1e-8);
            assertEquals(foot, frame.eye(.3));
        }
    }

    @Test void frontAndRearAgreeOnPhysicalUpEvenAcrossWorldPoles() {
        for (Vec3 vertical : new Vec3[]{new Vec3(0,1,0), new Vec3(0,-1,0), new Vec3(1,0,0),
                new Vec3(-1,0,0), new Vec3(0,0,1), new Vec3(0,0,-1), new Vec3(-1,.75,.25).normalize()}) {
            var frame = new SurfaceCamera(Vec3.ZERO, vertical);
            for (float yaw : new float[]{-359, -180, -90, 0, 33, 180, 359}) {
                for (float pitch : new float[]{-89.9f,-77, -19, 0, 23, 86, 89.9f}) {
                    float roll = frame.roll(yaw,pitch);
                    var rear = basis(yaw,pitch,roll);
                    var front = basis(yaw+180,-pitch,-roll);
                    var up = rear.transform(new Vector3f(0,1,0));
                    var forward = rear.transform(new Vector3f(0,0,-1));
                    var outward = vertical.toVector3f();
                    if (Math.abs(forward.dot(outward)) < .9999) {
                        var projected = outward.fma(-forward.dot(outward),forward).normalize();
                        assertTrue(up.dot(projected) > .99999);
                    }
                    assertEquals(-1,forward.dot(front.transform(new Vector3f(0,0,-1))),1e-5);
                    assertEquals(1,up.dot(front.transform(new Vector3f(0,1,0))),1e-5);
                }
            }
        }
    }

    private static Quaternionf basis(float yaw,float pitch,float roll) {
        return new Quaternionf().rotationYXZ((float)Math.toRadians(180-yaw),
                (float)Math.toRadians(-pitch),(float)Math.toRadians(-roll));
    }
}
