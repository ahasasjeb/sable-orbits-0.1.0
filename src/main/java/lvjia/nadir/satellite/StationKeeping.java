package lvjia.nadir.satellite;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import org.joml.Vector3d;

/** Elliptic reference in the moving primary's orbital plane. Rates are per game second. */
public final class StationKeeping {
    public static final double DEFAULT_AXIS = 42.164;
    public static final double DEFAULT_ECCENTRICITY = 0.012;
    public static final double DEFAULT_INCLINATION = Math.toRadians(9.2);
    static final int MAX_RADIUS = 8192;
    static final double MAX_FORCE = 512;

    private StationKeeping() {}

    public static double rate(Celestial type, double hostMass, double mass, double radius) {
        double r2 = radius * radius;
        // Ice, Trojans and sleeping rocks don't attract the craft in the gravity solver.
        double pairMass = type.fragment() ? hostMass : hostMass + mass;
        return OrbitMath.circularRelativeSpeed(r2, pairMass, 0, OrbitMath.SOLAR_G) / radius;
    }

    // Approach the requested angle along the arc, even for a 180 degree change.
    // A straight chord to the new position could take the craft through the planet.
    static Vector3d thrust(Vector3d position, Vector3d velocity, Vector3d gravity, double mass,
                           double radius, double phase, double rate, double radialSpeed, double radialAcceleration,
                           Vector3d result) {
        double r = Math.hypot(position.x, position.z);
        double angle = r > 1e-6 ? Math.atan2(position.z, position.x) : phase;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double radial = velocity.x * cos + velocity.z * sin;
        double tangent = velocity.z * cos - velocity.x * sin;
        double error = Math.IEEEremainder(phase - angle, Math.TAU);
        double limit = Math.min(16, MAX_FORCE / mass);
        double approach = radialSpeed + speed(radius - r, limit, 48);
        double orbit = radius * rate + speed(error * radius, limit, Math.min(6, Math.sqrt(radius * limit * 0.2)));
        double up = speed(-position.y, limit, 12);

        // Polar acceleration includes the centripetal term and the change of basis.
        double inward = tangent * tangent / Math.max(1, r);
        double a = 2 * (approach - radial) - inward + radialAcceleration;
        double b = 2 * (orbit - tangent) + (radial - radialSpeed) * tangent / Math.max(1, r);
        result.set(a * cos - b * sin, 2 * (up - velocity.y), a * sin + b * cos);
        result.sub(gravity).mul(mass);
        return limit(result, mass);
    }

    static double orbitRadius(double axis, double e, double phase) {
        return axis * (1 - e * e) / (1 + e * Math.cos(phase));
    }

    static double angularRate(double meanRate, double axis, double e, double radius) {
        return meanRate * Math.sqrt(1 - e * e) * axis * axis / (radius * radius);
    }

    static Vector3d limit(Vector3d force, double mass) {
        double cap = Math.min(MAX_FORCE, 16 * mass);
        if (force.lengthSquared() > cap * cap) force.normalize(cap);
        return force;
    }

    private static double speed(double error, double limit, double max) {
        // Reserve braking authority for simultaneous corrections on the other axes.
        double bound = Math.min(max, Math.sqrt(Math.abs(error) * limit * 0.5));
        return Math.clamp(0.65 * error, -bound, bound);
    }
}
