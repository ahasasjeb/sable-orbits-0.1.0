package lvjia.nadir.world;

import net.minecraft.core.Direction;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanetAtlasTest {
    @Test
    void firstPersonYawStaysOnTheSameTurnAsHandSway() {
        for (int turn = -3; turn <= 3; turn++) {
            float reference = 360 * turn + 181;
            for (float delta : new float[]{-2, -1, 0, 1}) {
                var look = new Vector3d(0, 0, 1).rotateY(Math.toRadians(-reference - delta));
                assertEquals(delta, SurfaceWalker.continuousYaw(look, reference) - reference, .001);
            }
        }
    }

    @Test
    void terrainAndFluidsUseTheSameFrameEvenOnTies() {
        for (var face : SurfaceFrame.values()) {
            assertEquals(Direction.UP, face.toLocal(face.up));
            assertEquals(Direction.DOWN, face.toLocal(face.down));
            assertEquals(Direction.EAST, face.toLocal(face.east));
            assertEquals(Direction.SOUTH, face.toLocal(face.south));
            assertEquals(face, SurfaceFrame.at(face.up.getStepX(), face.up.getStepY(), face.up.getStepZ()));
        }
        assertEquals(SurfaceFrame.BOTTOM, SurfaceFrame.at(63, -63, 63));
        assertEquals(SurfaceFrame.RIGHT, SurfaceFrame.at(63, 62, -63));
    }

    @Test
    void everyEdgeTurnsContinuouslyAndSymmetricallyInOneSpace() {
        for (var a : Direction.values()) for (var b : Direction.values()) {
            if (a.getAxis() == b.getAxis()) continue;
            var start = new Vector3d(a.getStepX(), a.getStepY(), a.getStepZ());
            var end = new Vector3d(b.getStepX(), b.getStepY(), b.getStepZ());
            var previous = start;
            for (int i = -100; i <= 100; i++) {
                var point = new Vector3d(start).mul(6.5 - .005 * i).fma(6.5 + .005 * i, end);
                var up = PlanetAtlas.up(point);
                assertEquals(1, up.length(), 1e-9);
                assertTrue(up.dot(previous) > .999);
                if (i == 0) assertEquals(up.dot(start), up.dot(end), 1e-9);
                previous = up;
            }
            assertEquals(1, previous.dot(end), 1e-9);
        }
        assertEquals(1, PlanetAtlas.up(new Vector3d(-2, 2, 2)).dot(new Vector3d(-1, 1, 1).normalize()), 1e-9);
    }
}
