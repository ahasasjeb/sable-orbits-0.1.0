package lvjia.nadir.client;

import lvjia.nadir.network.OrbitFrame;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrbitPredictionTest {
    @Test
    void followsTheWholeInclinedEllipseInTheMovingHostsFrame() {
        var center = new Vector3d(4_000_000, -3_000_000, 810_000);
        var drift = new Vector3d(1.4, 0.8, -0.6);
        double a = 384.4;
        double e = 0.0549;
        double mu = OrbitMath.SOLAR_G * OrbitMath.EARTH_MASS;
        var periapsis = new Vector3d(center).add(a * (1 - e), 0, 0);
        var velocity = new Vector3d(0, 0, Math.sqrt(mu * (1 + e) / (a * (1 - e)))).rotateX(-0.7).add(drift);
        var host = new OrbitFrame.Body(Celestial.EARTH, OrbitMath.EARTH_MASS, center, drift);
        var moon = new OrbitFrame.Body(Celestial.MOON, 0, periapsis, velocity);
        var points = OrbitPrediction.calculate(new OrbitFrame(List.of(moon, host))).getFirst().points();
        assertEquals(periapsis, points.getFirst());
        assertEquals(periapsis, points.getLast());
        assertEquals(a * (1 + e), points.get(points.size() / 2).distance(center), 1e-7);
        assertTrue(points.get(1).y > center.y);
        var secondFocus = new Vector3d(center).sub(2 * a * e, 0, 0);
        for (Vector3d point : points) {
            assertEquals(2 * a, point.distance(center) + point.distance(secondFocus), 1e-6);
        }
    }

    @Test
    void aDepartureAboveEscapeSpeedRemainsOpen() {
        var host = new OrbitFrame.Body(Celestial.EARTH, OrbitMath.EARTH_MASS, new Vector3d(), new Vector3d());
        var craft = new OrbitFrame.Body(Celestial.SATELLITE, 0, new Vector3d(50, 0, 0),
                new Vector3d(0, 0, 0.4), Celestial.EARTH);
        var points = OrbitPrediction.calculate(new OrbitFrame(List.of(host, craft))).getLast().points();
        assertTrue(points.getLast().length() > 2 * points.getFirst().length());
    }
}
