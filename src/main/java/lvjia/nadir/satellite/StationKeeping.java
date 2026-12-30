package lvjia.nadir.satellite;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.SystemScale;
import org.joml.Vector3d;

/** Horizontal circular reference in the moving primary's frame. All rates are per second. */
public final class StationKeeping {
    private static final double CUBE_RADIUS = Math.sqrt(3) / 2;
    private static final double[][] MOON_ENVELOPE = moonEnvelopes();
    static final int MAX_RADIUS = 512;
    static final double MAX_FORCE = 512;

    private StationKeeping() {}

    /** A parking orbit is a starting suggestion, not a restriction on player-planned transfers. */
    public static int earthParkingRadius(SystemScale scale) {
        return parkingRadius(Celestial.EARTH, scale.side(Celestial.EARTH) * CUBE_RADIUS, scale);
    }

    static int parkingRadius(Celestial primary, double measuredRadius, SystemScale scale) {
        double outer = Math.max(measuredRadius, outerMoonRadius(primary, scale));
        // Four actual blocks for the three-block probe and maneuvering clearance. Hardware does not scale.
        return Math.max(6, (int) Math.ceil(outer) + 4);
    }

    /** The outer surface of the furthest preset moon, with measured tidal allowance. No craft margin. */
    public static double outerMoonRadius(Celestial primary, SystemScale scale) {
        return MOON_ENVELOPE[scale.ordinal()][primary.ordinal()];
    }

    // Immutable preset envelopes, independent of individual worlds or live contacts.
    // Keep frequent onboard inspect() calls O(1) even when many computers poll the same target.
    private static double[][] moonEnvelopes() {
        var scales = SystemScale.values();
        var bodies = Celestial.values();
        var result = new double[scales.length][bodies.length];
        for (var scale : scales) {
            var outer = result[scale.ordinal()];
            for (var moon : bodies) {
                if (moon.primary == null) continue;
                int parent = moon.primary.ordinal();
                // Named asteroid moons are small block models rather than preset cubes.
                double radius = Math.max(2.5, scale.side(moon) * CUBE_RADIUS);
                double orbit = scale.apoapsis(moon);
                // The expanded Moon's solar-tide excursion reaches ~49.71 blocks in four nominal periods,
                // beyond its 47.22-block seed apoapsis. Budget 7% on this orbit, not on craft dimensions.
                if (moon == Celestial.MOON && scale == SystemScale.EXPANDED) orbit *= 1.07;
                outer[parent] = Math.max(outer[parent], orbit + radius);
            }
        }
        return result;
    }

    public static double rate(Celestial type, double hostMass, double mass, double radius, SystemScale scale) {
        double r2 = radius * radius;
        double gravity = OrbitMath.pairGravity(type, null) + type.localGravity(r2, scale);
        // Ice, Trojans and sleeping rocks don't attract the craft in the gravity solver.
        double pairMass = type.fragment() ? hostMass : hostMass + mass;
        return OrbitMath.circularRelativeSpeed(r2, pairMass, 0, gravity) / radius;
    }

    // Approach the requested angle along the arc, even for a 180 degree change.
    // A straight chord to the new position could take the craft through the planet.
    static Vector3d thrust(Vector3d position, Vector3d velocity, Vector3d gravity, double mass,
                           double radius, double phase, double rate, double radialSpeed, Vector3d result) {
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
        double a = 2 * (approach - radial) - inward;
        double b = 2 * (orbit - tangent) + radial * tangent / Math.max(1, r);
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
