package lvjia.nadir.fleet;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import org.joml.Vector3d;

import java.util.SplittableRandom;

/** A virtual ship needs only its route until somebody gets close. */
record FleetRoute(int number, Size size, Celestial primary, double radius, double speed, double phase,
                  double tilt, boolean avoids, int livery, Mission mission, Celestial second,
                  int direction, double weave, int dwell, int formation, double lateral, double trailing) {
    enum Mission { ORBIT, SHUTTLE, IMPACT, FORMATION }

    enum Size {
        SCOUT(3, 4, 1, 9),
        COURIER(4, 6, 2, 18),
        FREIGHTER(5, 7, 3, 27);

        final int halfWidth, halfLength, crew, buckets;

        Size(int halfWidth, int halfLength, int crew, int buckets) {
            this.halfWidth = halfWidth;
            this.halfLength = halfLength;
            this.crew = crew;
            this.buckets = buckets;
        }
    }

    private static final Celestial[] PORTS = {Celestial.EARTH, Celestial.MARS, Celestial.SATURN, Celestial.JUPITER,
            Celestial.VENUS, Celestial.MERCURY, Celestial.URANUS, Celestial.NEPTUNE, Celestial.PLUTO};
    private static final Celestial[] INNER = {Celestial.EARTH, Celestial.MARS, Celestial.VENUS, Celestial.MERCURY};

    static FleetRoute[] plan(long seed) {
        var random = new SplittableRandom(seed ^ 0x435245575f534849L);
        // Two draws favour busy systems while still allowing every count from 1 to 100.
        int count = Math.max(random.nextInt(1, 101), random.nextInt(1, 101));
        var ships = new FleetRoute[count];
        int group = count >= 22 && random.nextInt(4) == 0 ? random.nextInt(12, 19) : 0;
        int singles = count - group;
        for (int i = 0; i < singles; i++) {
            ships[i] = individual(i, random.split());
        }
        if (group > 0) formation(ships, singles, random.split());
        return ships;
    }

    private static FleetRoute individual(int i, SplittableRandom random) {
        Size size = Size.values()[i < 3 ? i : random.nextInt(3)];
        Celestial port = i < PORTS.length ? PORTS[i] : Celestial.SUN;
        int roll = i < 3 ? 0 : random.nextInt(10);
        Mission mission = roll < 5 ? Mission.ORBIT : roll < 8 ? Mission.SHUTTLE : Mission.IMPACT;
        Celestial second = null;
        if (mission == Mission.SHUTTLE) {
            // Keep transfers within the inner system, where the ships can finish them on a tank.
            int start = random.nextInt(INNER.length);
            port = INNER[start];
            second = INNER[(start + random.nextInt(1, INNER.length)) % INNER.length];
        } else if (mission == Mission.IMPACT) {
            port = PORTS[random.nextInt(PORTS.length)];
        }
        double radius = switch (port) {
            case SUN -> 1500 + (i - PORTS.length) * 48 + random.nextDouble(12);
            case JUPITER, SATURN -> random.nextDouble(174, 191);
            default -> random.nextDouble(67, 88);
        };
        double speed = switch (random.nextInt(3)) {
            case 0 -> random.nextDouble(0.25, 0.7);
            case 1 -> random.nextDouble(0.9, 1.8);
            default -> random.nextDouble(2.8, 4.6);
        };
        boolean avoids = i == 0 || i > 1 && random.nextInt(4) != 0;
        double weave = mission != Mission.IMPACT && random.nextBoolean() ? random.nextDouble(4, 11) : 0;
        double tilt = random.nextDouble(-28 + weave, 28 - weave) / radius;
        return new FleetRoute(i + 1, size, port, radius, speed, random.nextDouble(Math.TAU), tilt,
                avoids, random.nextInt(5), mission, second, random.nextBoolean() ? 1 : -1, weave,
                second == null ? 0 : random.nextInt(30, 91), 0, 0, 0);
    }

    private static void formation(FleetRoute[] ships, int start, SplittableRandom random) {
        int count = ships.length - start;
        double phase = random.nextDouble(Math.TAU);
        int livery = random.nextInt(5);
        // A rotating grid in the flight plane. Every member has the same angular rate.
        for (int i = 0; i < count; i++) {
            double side = (i % 3 - 1) * 27 + random.nextDouble(-1, 1);
            double back = (i / 3 - ((count - 1) / 3) * 0.5) * 27 + random.nextDouble(-1, 1);
            ships[start + i] = new FleetRoute(start + i + 1, Size.COURIER, Celestial.EARTH, 145, 1.2,
                    phase, 0, true, livery, Mission.FORMATION, null, 1, 0, 0, start + 1, side, back);
        }
    }

    FleetRoute withRadius(double value) {
        return radius == value ? this : new FleetRoute(number, size, primary, value, speed, phase, tilt,
                avoids, livery, mission, second, direction, weave, dwell, formation, lateral, trailing);
    }

    double angle(long tick) {
        return angle(tick, speed);
    }

    double angle(long tick, double cruise) {
        return phase + tick * 0.05 * direction * cruise / radius;
    }

    Vector3d offset(long tick) {
        return offsetAt(angle(tick));
    }

    // Powered patrols keep the crew's chosen cruise speed. Formation members
    // share one mean anomaly and one ellipse, with a rotating offset grid.
    double eccentricity() {
        return formation == 0 ? .02 + .01 * (number % 6) : .04;
    }

    double meanAtBearing(double bearing) {
        double e = eccentricity();
        double anomaly = Math.atan2(Math.sqrt(1 - e * e) * Math.sin(bearing), e + Math.cos(bearing));
        return anomaly - e * Math.sin(anomaly);
    }

    Vector3d offsetAt(double mean) {
        double e = eccentricity();
        double angle = OrbitMath.eccentricAnomaly(mean, e);
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double minor = radius * Math.sqrt(1 - e * e);
        return new Vector3d((radius + lateral) * cos - radius * e + trailing * sin, weave * Math.sin(3 * angle),
                (minor + lateral) * sin - trailing * cos).rotateX(tilt);
    }

    Vector3d tangent(long tick) {
        return tangentAt(angle(tick), speed);
    }

    Vector3d tangentAt(double mean, double cruise) {
        double e = eccentricity();
        double angle = OrbitMath.eccentricAnomaly(mean, e);
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double minor = radius * Math.sqrt(1 - e * e);
        return new Vector3d(-(radius + lateral) * sin + trailing * cos, 3 * weave * Math.cos(3 * angle),
                (minor + lateral) * cos + trailing * sin).mul(direction * cruise / (radius * (1 - e * cos))).rotateX(tilt);
    }
}
