package lvjia.nadir.satellite;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.SystemScale;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StationKeepingTest {
    private static final double DT = 0.025;
    private static double earthMass(SystemScale scale) { return 13 * 13 * 13 * 0.1 * scale.massScale(); }

    @Test void parkingRadiusClearsLunarApoapsisInBothWorldGenerations() {
        assertEquals(32, StationKeeping.earthParkingRadius(SystemScale.LEGACY));
        for (var scale : SystemScale.values()) {
            int parking = StationKeeping.earthParkingRadius(scale);
            double far = scale.apoapsis(Celestial.MOON);
            if (scale == SystemScale.EXPANDED) far = Math.max(far, 49.71); // four-period three-body regression
            double moonFarSurface = far + scale.side(Celestial.MOON) * Math.sqrt(3) / 2;
            assertTrue(parking >= moonFarSurface + 4);
            assertTrue(parking < moonFarSurface + 6);
            double moonHull = scale.side(Celestial.MOON) * Math.sqrt(3) / 2;
            assertTrue(StationKeeping.parkingRadius(Celestial.MOON, moonHull, scale) >= moonHull + 4);
        }
    }

    @Test
    void equilibriumNeedsNoThrust() {
        for (var scale : SystemScale.values()) {
            int r = StationKeeping.earthParkingRadius(scale);
            double rate = StationKeeping.rate(Celestial.EARTH, earthMass(scale), 12, r, scale);
            Vector3d force = StationKeeping.thrust(new Vector3d(r, 0, 0), new Vector3d(0, 0, r * rate),
                    new Vector3d(-r * rate * rate, 0, 0), 12, r, 0, rate, 0, new Vector3d());
            assertEquals(0, force.length(), 1e-10);
        }
    }

    @Test
    void payloadScalesForceUntilSaturation() {
        Vector3d velocity = new Vector3d(0, -0.25, 0);
        Vector3d position = new Vector3d(32, 0, 0);
        Vector3d force = new Vector3d();
        for (int mass : new int[]{12, 48, 1200}) {
            StationKeeping.thrust(position, velocity, new Vector3d(), mass, 32, 0, 0, 0, force);
            assertEquals(Math.min(StationKeeping.MAX_FORCE, mass * 0.5), force.y, 1e-8);
        }
    }

    @Test
    void canCorrectAlongBothDirectionsOfEveryAxis() {
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                var drift = new Vector3d().setComponent(axis, sign);
                var force = StationKeeping.thrust(new Vector3d(32, 0, 0), drift, new Vector3d(),
                        12, 32, 0, 0, 0, new Vector3d());
                assertTrue(force.get(axis) * sign < 0);
            }
        }
    }

    @Test
    void reversesPhaseWithoutCrossingEarthAndRecoversAfterBuilding() {
        for (var scale : SystemScale.values()) {
            int parking = StationKeeping.earthParkingRadius(scale);
            track(new Vector3d(parking, 0, 0), Math.PI, parking + 8, 90, parking - 2, scale);
        }
    }

    @Test
    void brakesFromInterplanetaryTransfer() {
        for (var scale : SystemScale.values()) {
            int parking = StationKeeping.earthParkingRadius(scale);
            track(new Vector3d(12000, -65, -750), 0.2, parking, 400, parking - 7, scale);
        }
    }

    private static void track(Vector3d position, double phase, double radius, int seconds, double clearance, SystemScale scale) {
        double hostMass = earthMass(scale);
        Vector3d velocity = new Vector3d(0, 0, 0.1);
        Vector3d force = new Vector3d();
        double mass = 12;
        for (int step = 0; step < seconds / DT; step++) {
            if (step == (seconds - 20) / DT) {
                mass += 400;
                position.add(0.8, 1, -0.4);
                velocity.add(0.3, -0.2, 0.5);
            }
            double rate = StationKeeping.rate(Celestial.EARTH, hostMass, mass, radius, scale);
            double r2 = position.lengthSquared();
            double g = OrbitMath.PLANET_G + Celestial.EARTH.localGravity(r2, scale);
            Vector3d gravity = new Vector3d(position).mul(-OrbitMath.gravityFactor(r2, g) * hostMass);
            StationKeeping.thrust(position, velocity, gravity, mass, radius, phase, rate, 0, force);
            assertTrue(force.isFinite() && force.length() <= StationKeeping.MAX_FORCE + 1e-8);
            velocity.fma(DT, gravity).fma(DT / mass, force);
            position.fma(DT, velocity);
            assertTrue(position.length() > clearance);
            phase += rate * DT;
        }
        assertEquals(0, position.distance(radius * Math.cos(phase), 0, radius * Math.sin(phase)), 0.02);
    }
}
