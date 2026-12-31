package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.companion.math.Pose3d;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.satellite.SolarTracking;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

final class ExposureSceneTest {
    private static final BlockAppearance.Material BLUE = new BlockAppearance.Material(0x367cc6, .36f, false);

    @Test void copiesStoragePivotRotationScaleAndPositionAtShutter() {
        var live = new Pose3d();
        live.position().set(312, 93, 16);
        live.rotationPoint().set(2_000_003.5, 37.5, -5_003_000.5);
        live.orientation().rotateY(.8);
        live.scale().set(1.5, .75, 2);
        var corner = new Vector3d(2_000_005.125, 38.5, -5_003_001.75);
        var expected = live.transformPosition(new Vector3d(corner));
        var pose = new SceneView.Pose(live);
        live.position().zero();
        live.rotationPoint().zero();
        live.orientation().identity();
        live.scale().set(1);
        assertTrue(expected.equals(pose.world(corner.x, corner.y, corner.z), 1e-10));
        assertEquals(new Vector3d(3, 1.5, 4), pose.half(2, 2, 2));
    }

    @Test void subpixelRockCanHitOneRayEvenAtVeryLongRange() {
        var eye = new Vector3d(2, 3, 4);
        var q = new Quaterniond();
        var v = new SceneView(eye, q, 100, 100, 90);
        eye.zero();
        q.rotateY(1.8);
        // 50.5,50.5: one pixel centre. 50.0,50.0: between pixels.
        assertTrue(v.visible(new Vector3d(1002, -997, -99_996), .1));
        assertFalse(v.visible(new Vector3d(2, 3, -99_996), .1));
        assertTrue(v.visible(new Vector3d(2, 3, -99_996), 2000));
        assertFalse(v.visible(new Vector3d(2, 3, 1000), .1));
        assertTrue(v.visible(new Vector3d(2, 3, 4), 1));
    }

    @Test void sixConnectedFluidBoundariesMergeToSixFacesNotSixteenSquaredEach() {
        var mesh = new SectionFaces();
        var t = new SectionFaces.Tile(BLUE, 1);
        for (int u = 0; u < 16; u++) for (int v = 0; v < 16; v++) {
            mesh.put(0, u, v, 15, t);
            mesh.put(1, 15, v, u, t);
            mesh.put(2, u, v, 0, t);
            mesh.put(3, 0, v, u, t);
            mesh.put(4, u, 15, v, t);
            mesh.put(5, u, 0, v, t);
        }
        var result = new ArrayList<CameraFrame.Cube>();
        mesh.flush(-16, 32, -80, new SceneView.Pose(null), result);
        assertEquals(6, result.size());
        for (int f = 0; f < 6; f++) {
            var c = result.get(f);
            assertEquals(1 << f, c.faces());
            assertEquals(.36f, c.opacity());
            assertEquals(BLUE.color(), c.tint());
            var p = c.center();
            var r = c.half();
            switch (f) {
                case 0 -> assertEquals(-64, p.z + r.z);
                case 1 -> assertEquals(0, p.x + r.x);
                case 2 -> assertEquals(-80, p.z - r.z);
                case 3 -> assertEquals(-16, p.x - r.x);
                case 4 -> assertEquals(48, p.y + r.y);
                case 5 -> assertEquals(32, p.y - r.y);
            }
        }
        mesh.flush(0,0,0, new SceneView.Pose(null), result);
        assertEquals(6, result.size(), "no previous section faces may leak into the next one");
    }

    @Test void partialFluidSurfacesKeepTheWaterlineAndGaps() {
        var mesh = new SectionFaces();
        var t = new SectionFaces.Tile(BLUE, .875f);
        for (int x = 0; x < 8; x++) {
            mesh.put(4, x, 5, 1, t);
            mesh.put(0, x, 5, 1, t);
            mesh.put(0, x, 6, 1, t);
        }
        var out = new ArrayList<CameraFrame.Cube>();
        mesh.flush(0,0,0, new SceneView.Pose(null), out);
        assertEquals(3, out.size());
        assertEquals(5.875, out.getLast().center().y + out.getLast().half().y);
        assertEquals(8, out.getFirst().half().x * 2);
        assertEquals(.875, out.getFirst().half().y * 2);
    }

    @Test void neighboringUnequalWaterHeightsEmitOnlyTheExposedInterval() {
        var mesh = new SectionFaces();
        assertNull(SectionFaces.Tile.fluidSide(BLUE, 1, 1), "full water has no internal face");
        assertNull(SectionFaces.Tile.fluidSide(BLUE, .5f, .5f), "equal waterlines have no seam");
        assertNull(SectionFaces.Tile.fluidSide(BLUE, .5f, 1), "the lower cell is fully covered");
        var step = SectionFaces.Tile.fluidSide(BLUE, 1, .5f);
        assertNotNull(step);
        for (int x = 0; x < 4; x++) {
            mesh.put(0, x, 5, 0, step);
            mesh.put(0, x, 6, 0, step);
        }
        mesh.put(1, 8, 5, 0, SectionFaces.Tile.fluidSide(BLUE, .875f, .25f));
        var out = new ArrayList<CameraFrame.Cube>();
        mesh.flush(0,0,0, new SceneView.Pose(null), out);
        assertEquals(3, out.size(), "merge along the waterline, never over vertical gaps");
        var first = out.getFirst();
        assertEquals(4, first.half().x * 2);
        assertEquals(5.5, first.center().y - first.half().y);
        assertEquals(6, first.center().y + first.half().y);
        assertEquals(.36f, first.opacity());
        var side = out.getLast();
        assertEquals(2, side.faces());
        assertEquals(5.25, side.center().y - side.half().y);
        assertEquals(5.875, side.center().y + side.half().y);
    }

    @Test void bundledLensOpensToMinusZWithoutAFullBlockOverIt() {
        var result = new ArrayList<CameraFrame.Cube>();
        CameraHardware.emit(CameraHardware.CORE, new SceneView.Pose(null), new Vector3d(), new Quaterniond(),
                new Vector3d(), result);
        double x = 4.5/16, y = 11.5/16, z = 1.0/16;
        var alongLens = result.stream().filter(c -> Math.abs(c.center().x - x) < c.half().x
                && Math.abs(c.center().y - y) < c.half().y).toList();
        assertFalse(alongLens.isEmpty());
        assertEquals(z, alongLens.stream().mapToDouble(c -> c.center().z - c.half().z).min().orElseThrow(), 1e-12);
        assertTrue(CameraHardware.WING.size() > 3, "preserve the individual collectors/busbars");
    }

    @Test void solarWingLeavesOnePixelAroundTheShaftAsItTurns() {
        var pivot = new Vector3d(.5, SolarTracking.HEIGHT, .5);
        assertEquals(1, CameraHardware.MOUNT.size());
        var shaft = CameraHardware.MOUNT.getFirst();
        assertTrue(pivot.equals(shaft.center(), 1e-12));
        var spar = CameraHardware.CORE.stream().filter(p -> p.half().x > .5).findFirst().orElseThrow();
        assertTrue(pivot.equals(spar.center(), 1e-12));
        assertEquals(1, spar.half().x + shaft.half().x, 1e-12, "the spar must meet both shafts");
        assertEquals(spar.half().y, shaft.half().y, 1e-12);
        assertEquals(spar.half().z, shaft.half().z, 1e-12);

        var pin = CameraHardware.WING.stream().filter(p -> pivot.equals(p.center(), 1e-12))
                .findFirst().orElseThrow();
        double halfSlot = CameraHardware.WING.stream().filter(p -> p != pin)
                .mapToDouble(p -> Math.abs(p.center().z - pivot.z) - p.half().z).min().orElseThrow();
        assertEquals(halfSlot, pin.half().z, 1e-12, "the pin must reach the panel frames");

        // Project the fixed shaft onto the moving slot normal, including the worst-case diagonal.
        double diagonal = Math.toDegrees(Math.atan2(shaft.half().y, shaft.half().z));
        for (double pitch : new double[]{-180, -90, -diagonal, 0, diagonal, 90, 180}) {
            for (int tilt = -90; tilt <= 90; tilt += 15) {
                var rotation = new SolarTracking.Angles((float) pitch, tilt).rotation();
                var normal = rotation.transform(new Vector3d(0, 0, 1)).absolute();
                assertTrue(halfSlot - normal.dot(shaft.half()) >= 1.0 / 16 - 1e-12);
            }
        }
    }

    @Test void oversizeExposureIsExplicitlyRejectedBeforeQueueing() {
        var budget = new SceneCapture.Budget(3072);
        budget.add(1024);
        assertEquals(3072, budget.used);
        assertThrows(IllegalArgumentException.class, () -> budget.add(1));
        assertThrows(IllegalArgumentException.class, () -> new SceneCapture.Budget(1));
    }
}
