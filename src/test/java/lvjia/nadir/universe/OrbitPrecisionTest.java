package lvjia.nadir.universe;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrbitPrecisionTest {
    @Test void everyApoapsisFitsInsideTheNativeWorld() {
        // Every procedural belt orbit has a < 49 AU and e < .16. The ringlets
        // and reference satellite are smaller than the most distant moon.
        double outer = 49 * 1.16 * Celestial.AU;
        double moon = 0;
        double movingMass = 0;
        for (var body : Celestial.values()) {
            if (body.orbit == null) continue;
            double far = body.orbit.axis() * (1 + body.orbit.eccentricity());
            if (body.primary == null) outer = Math.max(outer, far);
            else moon = Math.max(moon, far);
            movingMass += body.coreMass;
        }
        // Each family is centred first, then the whole system. Bound both shifts
        // even in the worst case when all bodies are on the same side.
        double reach = (outer + 2 * moon) * (1 + movingMass / Celestial.SUN.coreMass);
        for (double x : new double[]{-reach, -262144.125, -262144, -262143.875, 0, reach}) {
            assertTrue(Math.abs(x) < 29_999_984);
            double y = x - OrbitalSpace.offset(x);
            assertTrue(y >= -64 && y < 448);
        }
    }

    @Test void changingHeightBandsPreservesHorizontalMotion() {
        for (double sign : new double[]{1, -1}) {
            double x = -262144 - sign * .25;
            var actual = new Vector3d(x, 447.75, 0);
            var velocity = new Vector3d(sign, 1, 0);
            var state = new OrbitPrecision(actual, velocity);
            actual.fma(.5, velocity);
            state.finish(actual, velocity, .5, 4);
            assertTrue(state.wrap(true));
            assertEquals(x + sign * .5, state.position.x, 1e-8);
            assertEquals(-63.75, state.position.y);
            assertEquals(512, state.yOffset);
            assertFalse(state.wrap(true));
            var lab = new OrbitPrecision(new Vector3d(0, 300, 0), velocity);
            assertFalse(lab.wrap(false));
        }
    }

    @Test void crossingABandAndReloadingPreservesInclination() {
        var actual = new Vector3d(13_223_000, 447.95, 4_602_000);
        var speed = new Vector3d(0, 2, 0);
        var state = new OrbitPrecision(actual, speed);
        state.yOffset = OrbitalSpace.offset(-3_903_665);
        double y = actual.y + state.yOffset;
        actual.y += .1;
        state.finish(actual, speed, .05, 4);
        assertTrue(state.wrap(true));
        assertEquals(y + .1, state.position.y + state.yOffset, 1e-8);
        for (var v : new Vector3d[]{speed, new Vector3d(0, 3, 0)}) {
            var restored = OrbitPrecision.restore(state.encode(), state.position, v);
            assertNotNull(restored);
            assertEquals(y + .1, restored.position.y + restored.yOffset, 1e-8);
            assertEquals(v, restored.velocity);
        }
    }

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
