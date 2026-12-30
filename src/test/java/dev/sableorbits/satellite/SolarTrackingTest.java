package dev.sableorbits.satellite;

import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SolarTrackingTest {
    @Test
    void fixedPanelsOnlyCollectLightOnTheirFrontFace() {
        var sun = new Vector3d(0, 0, 100);
        assertEquals(0, SolarTracking.FLAT.incidence(sun));
        assertEquals(1, new SolarTracking.Angles(90, 0).incidence(sun), 1e-9);
        assertEquals(0, new SolarTracking.Angles(-90, 0).incidence(sun));
        assertEquals(0.5, new SolarTracking.Angles(30, 0).incidence(sun), 1e-9);
        var angled = new Vector3d(12, -7, 62);
        assertEquals(1, SolarTracking.aim(angled).incidence(angled), 1e-12);
    }

    @Test
    void bothWingsTrackFromTheirOwnPivotsOnRotatingCraft() {
        Vector3d core = new Vector3d(12000, 181, -5000);
        for (int step = 0; step < 360; step++) {
            float angle = (float) Math.toRadians(step);
            var craft = new Quaternionf().rotateXYZ(angle, 3 * angle, -2 * angle);
            var sun = new Vector3d(core).add(55 * Math.cos(angle), 12, 55 * Math.sin(angle));
            for (int wing : new int[]{-1, 1}) {
                Vector3d pivot = craft.transform(new Vector3d(wing, SolarTracking.OFFSET, 0)).add(core);
                Vector3d expected = sun.sub(pivot, new Vector3d()).normalize();
                var panel = SolarTracking.orientation(sun, core, craft, wing);
                Vector3d normal = craft.transform(panel.transform(new Vector3d(0, 1, 0)));
                assertEquals(0, expected.distance(normal), 1e-6);
            }
        }
    }

    @Test
    void handlesAxisAlignedAndMissingSun() {
        var pivot = new Vector3d(1, SolarTracking.OFFSET, 0);
        var core = new Vector3d();
        var craft = new Quaternionf();
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                var direction = new Vector3d().setComponent(axis, sign);
                var sun = pivot.add(direction, new Vector3d());
                var panel = SolarTracking.orientation(sun, core, craft, 1);
                assertEquals(0, direction.distance(panel.transform(new Vector3d(0, 1, 0))), 1e-6);
            }
        }
        assertEquals(new Quaternionf(), SolarTracking.orientation(null, core, craft, 1));
        assertEquals(new Quaternionf(), SolarTracking.orientation(pivot, core, craft, 1));
    }
}
