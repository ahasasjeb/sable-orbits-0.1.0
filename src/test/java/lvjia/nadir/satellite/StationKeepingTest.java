package lvjia.nadir.satellite;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StationKeepingTest {
    private static final double DT = 0.025;
    private static final double EARTH_MASS = Celestial.EARTH.coreMass;
    private static final double RADIUS = StationKeeping.DEFAULT_AXIS;

    @Test
    void eccentricReferenceNeedsNoBurnAtEitherApsis() {
        double e = StationKeeping.DEFAULT_ECCENTRICITY;
        double mean = StationKeeping.rate(Celestial.EARTH, EARTH_MASS, 12, RADIUS);
        double mu = OrbitMath.SOLAR_G * (EARTH_MASS + 12);
        for (double phase : new double[]{0, Math.PI}) {
            double r = StationKeeping.orbitRadius(RADIUS, e, phase);
            double rate = StationKeeping.angularRate(mean, RADIUS, e, r);
            double x = r * Math.cos(phase);
            var gravity = new Vector3d(-mu * x / (r * r * r), 0, 0);
            var force = StationKeeping.thrust(new Vector3d(x, 0, 0), new Vector3d(0, 0, x * rate),
                    gravity, 12, r, phase, rate, 0, r * rate * rate - mu / (r * r), new Vector3d());
            assertEquals(0, force.length(), 1e-10);
        }
    }

    @Test
    void equilibriumNeedsNoThrust() {
        double rate = StationKeeping.rate(Celestial.EARTH, EARTH_MASS, 12, RADIUS);
        Vector3d force = StationKeeping.thrust(new Vector3d(RADIUS, 0, 0), new Vector3d(0, 0, RADIUS * rate),
                new Vector3d(-RADIUS * rate * rate, 0, 0), 12, RADIUS, 0, rate, 0, 0, new Vector3d());
        assertEquals(0, force.length(), 1e-10);
    }

    @Test
    void payloadScalesForceUntilSaturation() {
        Vector3d velocity = new Vector3d(0, -0.25, 0);
        Vector3d position = new Vector3d(RADIUS, 0, 0);
        Vector3d force = new Vector3d();
        for (int mass : new int[]{12, 48, 1200}) {
            StationKeeping.thrust(position, velocity, new Vector3d(), mass, RADIUS, 0, 0, 0, 0, force);
            assertEquals(Math.min(StationKeeping.MAX_FORCE, mass * 0.5), force.y, 1e-8);
        }
    }

    @Test
    void canCorrectAlongBothDirectionsOfEveryAxis() {
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                var drift = new Vector3d().setComponent(axis, sign);
                var force = StationKeeping.thrust(new Vector3d(RADIUS, 0, 0), drift, new Vector3d(),
                        12, RADIUS, 0, 0, 0, 0, new Vector3d());
                assertTrue(force.get(axis) * sign < 0);
            }
        }
    }

    @Test
    void reversesPhaseWithoutCrossingEarthAndRecoversAfterBuilding() {
        track(new Vector3d(RADIUS, 0, 0), Math.PI, 84, 90, RADIUS - 2);
    }

    @Test
    void brakesFromInterplanetaryTransfer() {
        track(new Vector3d(12000, -65, -750), 0.2, RADIUS, 400, RADIUS - 7);
    }

    private static void track(Vector3d position, double phase, double radius, int seconds, double clearance) {
        Vector3d velocity = new Vector3d(0, 0, 0.1);
        Vector3d force = new Vector3d();
        double mass = 12;
        for (int step = 0; step < seconds / DT; step++) {
            if (step == (seconds - 20) / DT) {
                mass += 400;
                position.add(0.8, 1, -0.4);
                velocity.add(0.3, -0.2, 0.5);
            }
            double rate = StationKeeping.rate(Celestial.EARTH, EARTH_MASS, mass, radius);
            double r2 = position.lengthSquared();
            double g = OrbitMath.SOLAR_G;
            Vector3d gravity = new Vector3d(position).mul(-OrbitMath.gravityFactor(r2, g) * EARTH_MASS);
            StationKeeping.thrust(position, velocity, gravity, mass, radius, phase, rate, 0, 0, force);
            assertTrue(force.isFinite() && force.length() <= StationKeeping.MAX_FORCE + 1e-8);
            velocity.fma(DT, gravity).fma(DT / mass, force);
            position.fma(DT, velocity);
            assertTrue(position.length() > clearance);
            phase += rate * DT;
        }
        assertEquals(0, position.distance(radius * Math.cos(phase), 0, radius * Math.sin(phase)), 0.02);
    }
}
