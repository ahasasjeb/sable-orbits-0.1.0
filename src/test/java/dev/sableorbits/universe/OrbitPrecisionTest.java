package dev.sableorbits.universe;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrbitPrecisionTest {
    @Test void repeatedSavesMatchUninterruptedSimulation() {
        var pos = new Vector3d(80000, 128, 128);
        var speed = new Vector3d(0.125, 0, 0);
        var uninterrupted = new OrbitPrecision(pos, speed);
        var loaded = new OrbitPrecision(pos, speed);
        for (int i = 0; i < 10000; i++) {
            var dv = new Vector3d(1e-10, 0, 0);
            uninterrupted.kick(new Vector3d(dv), 1);
            loaded.kick(dv, 1);
            speed.x = (float)(speed.x + dv.x);
            pos.x = (float)(pos.x + speed.x * 0.01);
            boolean move = uninterrupted.finish(pos, speed, 0.01, 4);
            assertEquals(move, loaded.finish(pos, speed, 0.01, 4));
            if (move) pos.x = (float) loaded.position.x;
            loaded = OrbitPrecision.restore(loaded.encode(), pos, speed);
            assertNotNull(loaded);
            assertArrayEquals(uninterrupted.encode(), loaded.encode());
        }
        assertEquals(0.125001, loaded.velocity.x + loaded.remainder.x, 1e-11);
        assertEquals(80012.50005, loaded.position.x, 1e-7);
        assertNull(OrbitPrecision.restore(loaded.encode(), pos, new Vector3d(8)));
        assertNull(OrbitPrecision.restore(loaded.encode(), new Vector3d(), speed));
        var bad = loaded.encode();
        bad[6] = Double.doubleToLongBits(Double.NaN);
        assertNull(OrbitPrecision.restore(bad, pos, speed));
    }
}
