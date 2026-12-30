package lvjia.nadir.fleet;

import lvjia.nadir.satellite.StationKeeping;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SystemScale;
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

        // Stock hull + real outboard hardware, not astronomical units. Include the far block faces
        // and two blocks for mass-origin variation and manoeuvring; player-built craft are not resized.
        double stockClearance() {
            double x = halfWidth + (this == SCOUT ? 3.5 : 2.5);
            double y = this == SCOUT ? 4.5 : 5.5;
            double z = halfLength + 2.5;
            return Math.ceil(Math.sqrt(x*x + y*y + z*z)) + 2;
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
            case SUN -> 180 + (i - PORTS.length) * 48 + random.nextDouble(12);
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

    /** Move only the original factory patrol band. The seeded spread, cruise speed, weave, livery
     * and ports survive; clamping individual radii would instead pile the whole fleet into one lane. */
    FleetRoute forLayout(SystemScale scale) {
        if (scale != SystemScale.EXPANDED || primary == Celestial.SUN
                || mission != Mission.ORBIT && mission != Mission.SHUTTLE) return this;
        double outside = StationKeeping.outerMoonRadius(primary, scale);
        if (second != null) outside = Math.max(outside, StationKeeping.outerMoonRadius(second, scale));
        if (outside <= 0) return this;
        double base = primary == Celestial.JUPITER || primary == Celestial.SATURN ? 174 : 67;
        double shift = Math.ceil(outside + size.stockClearance()) - base;
        if (shift <= 0) return this;
        double r = radius + shift;
        // Preserve the original vertical travel rather than raising the flight corridor as it widens.
        double t = Math.asin(radius * Math.sin(tilt) / r);
        return new FleetRoute(number, size, primary, r, speed, phase, t, avoids, livery, mission, second,
                direction, weave, dwell, formation, lateral, trailing);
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

    Vector3d offsetAt(double angle) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        return new Vector3d((radius + lateral) * cos + trailing * sin, weave * Math.sin(3 * angle),
                (radius + lateral) * sin - trailing * cos).rotateX(tilt);
    }

    Vector3d tangent(long tick) {
        return tangentAt(angle(tick), speed);
    }

    Vector3d tangentAt(double angle, double cruise) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        return new Vector3d(-(radius + lateral) * sin + trailing * cos, 3 * weave * Math.cos(3 * angle),
                (radius + lateral) * cos + trailing * sin).mul(direction * cruise / radius).rotateX(tilt);
    }
}
