package lvjia.nadir.world;

import net.minecraft.core.Direction;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlanetAtlasTest {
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
