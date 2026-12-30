package dev.sableorbits.satellite;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProximityTest {
    @Test
    void earlyRejectionMatchesFullFourSecondSweep() {
        var rng = new Random(12619);
        var sensor = new Proximity();
        for (int scan = 0; scan < 200; scan++) {
            sensor.reset(new Vector3d(), new Vector3d(), 2);
            UUID expected = null;
            double earliest = 4;
            double closest = Double.MAX_VALUE;
            for (int i = 0; i < 256; i++) {
                UUID id = new UUID(scan, i);
                var speed = new Vector3d(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian()).mul(50);
                var pos = new Vector3d(speed).mul(-rng.nextDouble(6))
                        .add(rng.nextGaussian() * 10, rng.nextGaussian() * 10, rng.nextGaussian() * 10);
                sensor.check(id, pos, speed, 2.5);
                double dot = pos.dot(speed);
                if (dot > 0.1) continue;
                double t = Math.clamp(-dot / speed.lengthSquared(), 0, 4);
                double margin = pos.fma(t, speed).length() - 5.25;
                if (margin < 0 && (t < earliest || t == earliest && margin < closest)) {
                    expected = id;
                    earliest = t;
                    closest = margin;
                }
            }
            assertEquals(expected, sensor.threat);
            assertEquals(earliest, sensor.eta, 1e-10);
            assertEquals(closest, sensor.clearance, 1e-10);
            assertTrue(sensor.escape.isFinite());
        }
    }

    @Test
    void stationaryOverlapDoesNotNormalizeAZeroVector() {
        var sensor = new Proximity();
        sensor.reset(new Vector3d(), new Vector3d(), 1.5);
        UUID id = new UUID(0, 1);
        sensor.check(id, new Vector3d(), new Vector3d(), 1);
        assertEquals(id, sensor.threat);
        assertEquals(1, sensor.escape.length(), 1e-10);
    }
}
