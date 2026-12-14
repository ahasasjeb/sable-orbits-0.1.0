package dev.sableorbits;

/** The softened two-body law shared by the simulation and circular-orbit initializer. */
public final class OrbitMath {
    static final double G = 160.0;
    // Relative to the original 250-block/AU simulation. At 20 TPS a second now
    // advances about one orbital hour. Scaling G by rate² preserves orbit shapes.
    public static final double ORBIT_RATE = 1.0 / 36.0;
    static final double SOLAR_G = 0.02 * ORBIT_RATE * ORBIT_RATE;
    static final double SOFTENING = 1.0;
    static final double MAX_PAIR_ACCELERATION = 100.0;

    private OrbitMath() {}

    // With softened gravity the orbital period scales as (r² + ε²)^(3/4).
    static double resonantRadius(double inner, double periodRatio) {
        double epsilon2 = SOFTENING * SOFTENING;
        return Math.sqrt((inner * inner + epsilon2) * Math.pow(periodRatio, 4.0 / 3.0) - epsilon2);
    }

    static double impulseFactor(double r2, double a, double b, double dt, double gravity) {
        double softened = r2 + SOFTENING * SOFTENING;
        double forceFactor = gravity * a * b / (softened * Math.sqrt(softened));
        double cap = MAX_PAIR_ACCELERATION * Math.min(a, b);
        return dt * Math.min(forceFactor, cap / Math.sqrt(r2));
    }

    static double circularRelativeSpeed(double r2, double a, double b, double gravity) {
        double softened = r2 + SOFTENING * SOFTENING;
        return Math.sqrt(gravity * (a + b) * r2 / (softened * Math.sqrt(softened)));
    }
}
