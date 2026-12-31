package lvjia.nadir.fleet;

import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class HullEnvelopeTest {
    @Test void includesTheOuterFacesAndUsesTheActualOffCentreMass() {
        var bounds = new BoundingBox3i(-6, -3, -8, 6, 5, 8);
        var center = new Vector3d(1.25, .7, -.8);
        // Farthest point = the west, top, south corner (-6, 6, 9), in **plot** coordinates.
        assertEquals(center.distance(-6, 6, 9), HullEnvelope.radius(bounds, center, 9), 1e-12);
        assertTrue(HullEnvelope.radius(bounds, center, 9) > 9); // old halfLength + 3 missed it
        var shift = new Vector3d(30_000, 70, -20_000);
        bounds.move(30_000, 70, -20_000);
        assertEquals(center.distance(-6, 6, 9), HullEnvelope.radius(bounds, center.add(shift, new Vector3d()), 9), 1e-10);
    }

    @Test void broadPhaseIncludesAnObstacleAtTheEndOfAnOffCentreExtension() {
        var center = new Vector3d(.5, .5, .5);
        var target = new BoundingBox3d(201, 0, 0, 202, 1, 1);
        var targetOffset = new Vector3d();
        assertFalse(HullEnvelope.withinScan(target, center, targetOffset, 9)); // beyond a stock ship's sensor
        double radius = HullEnvelope.radius(new BoundingBox3i(-1,-1,-1,200,1,1), center, 9);
        assertTrue(HullEnvelope.withinScan(target, center, targetOffset, radius));
        assertFalse(HullEnvelope.withinScan(new BoundingBox3d(400,0,0,401,1,1), center, targetOffset, radius));
    }

    @Test void neighbouringBandsShareAGlobalScanButDistantLayersDoNot() {
        for (double band : new double[]{512, 1408}) { // planetary and space-lab chart heights
            double boundary = 192 + band / 2;
            var eye = new Vector3d(0, boundary - 1, 0);
            var adjacent = new BoundingBox3d(-1, boundary + 1 - band, -1, 1, boundary + 2 - band, 1);
            assertTrue(HullEnvelope.withinScan(adjacent, eye, new Vector3d(0, band, 0), 9));
            assertFalse(HullEnvelope.withinScan(adjacent, eye, new Vector3d(), 9));
            assertFalse(HullEnvelope.withinScan(adjacent, eye, new Vector3d(0, 2 * band, 0), 9));
        }
    }

    @Test void doesNotApplyTheNewCourierShapeToExistingOrExtendedShips() {
        var center = new Vector3d(.5, .5, .5);
        var small = new BoundingBox3i(-1,-1,-1,1,1,1);
        assertEquals(Math.sqrt(3)*1.5, HullEnvelope.radius(small, center,9), 1e-12);
        small.expandTo(2,0,15); // simulated player extension: no blueprint change, radius changes
        assertTrue(HullEnvelope.radius(small, center,9) > 15.5);
        assertEquals(9, HullEnvelope.radius(BoundingBox3i.EMPTY, center,9));
        assertEquals(9, HullEnvelope.radius(small,new Vector3d(Double.NaN),9));
    }
}
