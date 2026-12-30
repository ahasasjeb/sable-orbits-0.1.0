package lvjia.nadir.universe;

import org.joml.Vector3d;

/** The softened two-body law shared by the simulation and orbit initialization. */
public final class OrbitMath {
    public static final double G = 160.0;
    private static final double ORBIT_RATE = 1.0 / 36.0;
    public static final double SOLAR_G = 0.02 * ORBIT_RATE * ORBIT_RATE;
    public static final double MASS_SCALE = SystemScale.EXPANDED.massScale();
    // Calibrated in the 375-block layout. At fixed density and orbital clock, mass (and thus GM)
    // grows as length cubed. Keep G unchanged: scaling both mass and G would count expansion twice.
    public static final double PLANET_G = SOLAR_G * 1.5 * 1.5 * 1.5 / 4096;
    static final double SOFTENING = 1.0;
    static final double MAX_PAIR_ACCELERATION = 100.0;

    private OrbitMath() {}

    public static double pairGravity(Celestial a, Celestial b) {
        return (a != null && a.side > 0) || (b != null && b.side > 0) ? PLANET_G : SOLAR_G;
    }

    public record State(Vector3d position, Vector3d velocity) {
        // Rotate the complete orbit, including the radial speed on an ellipse.
        State rotated(double angle) {
            Vector3d axis = position.cross(velocity, new Vector3d()).normalize();
            return new State(new Vector3d(position).rotateAxis(angle, axis.x, axis.y, axis.z),
                    new Vector3d(velocity).rotateAxis(angle, axis.x, axis.y, axis.z));
        }
    }

    /** Distances in blocks, angles in radians. The orbital plane is XZ with +Y up. */
    record Elements(double axis, double eccentricity, double tilt, double longitude, double periapsis, double node) {
        static Elements solar(double au, double e, double inclination, double longitude, double perihelion, double node) {
            double axis = au * SystemScale.EXPANDED.au();
            // Absolute world-height budgets: giant planets need space for inclined moons and rings.
            double maxHeight = au > 5 && au < 31 ? 72 : 112;
            double tilt = Math.min(Math.toRadians(inclination), Math.asin(Math.min(1, maxHeight / (axis * (1 + e)))));
            return new Elements(axis, e, -tilt, Math.toRadians(longitude), Math.toRadians(perihelion), Math.toRadians(node));
        }

        // The inner orbit is already in blocks. For softened gravity T scales as (r² + ε²)^(3/4).
        Elements resonant(double periodRatio, double phase, double e) {
            double radius = resonantAxis(axis, periodRatio);
            return new Elements(radius, e, tilt, Math.toRadians(phase), periapsis, node);
        }

        static double resonantAxis(double inner, double ratio) {
            double epsilon2 = SOFTENING * SOFTENING;
            return Math.sqrt((inner * inner + epsilon2) * Math.pow(ratio, 4.0 / 3.0) - epsilon2);
        }

        State initial(double circularSpeed) {
            double mean = Math.IEEEremainder(longitude - periapsis, Math.TAU);
            double anomaly = mean;
            for (int i = 0; i < 8; i++) {
                double correction = (anomaly - eccentricity * Math.sin(anomaly) - mean)
                        / (1 - eccentricity * Math.cos(anomaly));
                anomaly -= correction;
                if (Math.abs(correction) < 1e-13) break;
            }
            double cos = Math.cos(anomaly);
            double sin = Math.sin(anomaly);
            double aspect = Math.sqrt(1 - eccentricity * eccentricity);
            double speed = circularSpeed / (1 - eccentricity * cos);
            return new State(orient(axis * (cos - eccentricity), axis * aspect * sin),
                    orient(-speed * sin, speed * aspect * cos));
        }

        private Vector3d orient(double x, double z) {
            return new Vector3d(x, 0, z).rotateY(node - periapsis).rotateX(tilt).rotateY(-node);
        }
    }

    public static double gravityFactor(double r2, double gravity) {
        double softened = r2 + SOFTENING * SOFTENING;
        return gravity / (softened * Math.sqrt(softened));
    }

    public static double impulseFactor(double r2, double a, double b, double dt, double gravity) {
        double forceFactor = gravityFactor(r2, gravity) * a * b;
        double cap = MAX_PAIR_ACCELERATION * Math.min(a, b);
        return dt * Math.min(forceFactor, cap / Math.sqrt(r2));
    }

    public static double testParticleFactor(double r2, double sourceMass, double gravity) {
        return Math.min(gravityFactor(r2, gravity) * sourceMass, MAX_PAIR_ACCELERATION / Math.sqrt(r2));
    }

    public static double circularRelativeSpeed(double r2, double a, double b, double gravity) {
        return Math.sqrt(gravityFactor(r2, gravity) * (a + b) * r2);
    }
}
