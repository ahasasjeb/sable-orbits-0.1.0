package lvjia.nadir.universe;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/** One length, mass and time scale for all simulated solar-system bodies. */
public final class OrbitMath {
    public static final double KM_PER_BLOCK = 1_000;
    public static final double TIME_SCALE = 86_400.0 / 1_200;
    public static final double DAY_SECONDS = 86_400 / TIME_SCALE;
    public static final double EARTH_GM = 398_600.43550702266; // km³ / s², DE440
    public static final double EARTH_MASS = 1e9;
    public static final double SOLAR_G = EARTH_GM / EARTH_MASS * TIME_SCALE * TIME_SCALE
            / (KM_PER_BLOCK * KM_PER_BLOCK * KM_PER_BLOCK);
    // The command-created cobblestone pair uses its own laboratory units.
    public static final double G = 160.0;
    private static final double MAX_PAIR_ACCELERATION = 100.0;
    static final double OBLIQUITY = Math.toRadians(84381.448 / 3600); // IAU76 J2000

    private OrbitMath() {}

    public record State(Vector3d position, Vector3d velocity) {
        // Rotate the complete orbit, including the radial speed on an ellipse.
        State rotated(double angle) {
            Vector3d axis = position.cross(velocity, new Vector3d()).normalize();
            return new State(new Vector3d(position).rotateAxis(angle, axis.x, axis.y, axis.z),
                    new Vector3d(velocity).rotateAxis(angle, axis.x, axis.y, axis.z));
        }
    }

    /** J2000 ecliptic elements. Input angles are in degrees, stored in radians. */
    record Elements(double axis, double eccentricity, double inclination, double node,
                    double argumentOfPeriapsis, double meanAnomaly) {
        static Elements solar(double au, double e, double i, double node, double argument, double mean) {
            return new Elements(au * Celestial.AU, e, Math.toRadians(i), Math.toRadians(node),
                    Math.toRadians(argument), Math.toRadians(mean));
        }

        static Elements satellite(double km, double e, double i, double node, double argument, double mean) {
            return new Elements(km / KM_PER_BLOCK, e, Math.toRadians(i), Math.toRadians(node),
                    Math.toRadians(argument), Math.toRadians(mean));
        }

        Quaterniond plane() {
            // The astronomical (X,Y,Z) axes map to game (X,Z,Y). The
            // reflection reverses the handedness of each right-handed turn.
            return new Quaterniond().rotateY(-node).rotateX(-inclination).rotateY(-argumentOfPeriapsis);
        }

        State around(double hostMass, double orbitingMass) {
            return initial(Math.sqrt(SOLAR_G * (hostMass + orbitingMass) / axis));
        }

        State initial(double speedAtAxis) {
            double anomaly = eccentricAnomaly(meanAnomaly, eccentricity);
            double cos = Math.cos(anomaly);
            double sin = Math.sin(anomaly);
            double aspect = Math.sqrt(1 - eccentricity * eccentricity);
            double speed = speedAtAxis / (1 - eccentricity * cos);
            Quaterniond frame = plane();
            var position = new Vector3d(axis * (cos - eccentricity), 0, axis * aspect * sin);
            var velocity = new Vector3d(-speed * sin, 0, speed * aspect * cos);
            return new State(frame.transform(position), frame.transform(velocity));
        }
    }

    public static double eccentricAnomaly(double mean, double eccentricity) {
        mean = Math.IEEEremainder(mean, Math.TAU);
        double anomaly = eccentricity < 0.8 ? mean : Math.copySign(Math.PI, mean);
        for (int i = 0; i < 16; i++) {
            double correction = (anomaly - eccentricity * Math.sin(anomaly) - mean)
                    / (1 - eccentricity * Math.cos(anomaly));
            anomaly -= correction;
            if (Math.abs(correction) < 1e-13) break;
        }
        return anomaly;
    }

    /** J2000 ICRF pole and prime meridian, in degrees. Period is signed in Earth days. */
    record Spin(double rightAscension, double declination, double meridian, double period) {
        Quaterniond orientation() {
            return new Quaterniond().rotateX(OBLIQUITY)
                    .rotateY(-Math.toRadians(rightAscension + 90))
                    .rotateX(Math.toRadians(declination - 90))
                    .rotateY(-Math.toRadians(meridian));
        }
    }

    public static double gravityFactor(double r2, double gravity) {
        return r2 > 0 ? gravity / (r2 * Math.sqrt(r2)) : 0;
    }

    public static double impulseFactor(double r2, double a, double b, double dt, double gravity) {
        // The acceleration cap matters only for objects intersecting a core.
        double forceFactor = gravityFactor(r2, gravity) * a * b;
        double cap = MAX_PAIR_ACCELERATION * Math.min(a, b);
        return dt * Math.min(forceFactor, cap / Math.sqrt(r2));
    }

    public static double testParticleFactor(double r2, double sourceMass, double gravity) {
        return Math.min(gravityFactor(r2, gravity) * sourceMass, MAX_PAIR_ACCELERATION / Math.sqrt(r2));
    }

    public static double circularRelativeSpeed(double r2, double a, double b, double gravity) {
        return r2 > 0 ? Math.sqrt(gravity * (a + b) / Math.sqrt(r2)) : 0;
    }
}
