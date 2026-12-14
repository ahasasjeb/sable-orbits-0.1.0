package dev.sableorbits;

/** The softened two-body law shared by the simulation and circular-orbit initializer. */
final class OrbitMath {
    static final double G = 160.0;
    static final double SOFTENING = 1.0;
    static final double MAX_PAIR_ACCELERATION = 100.0;

    private OrbitMath() {}

    static double impulseFactor(double r2, double a, double b, double dt) {
        double softened = r2 + SOFTENING * SOFTENING;
        double forceFactor = G * a * b / (softened * Math.sqrt(softened));
        double cap = MAX_PAIR_ACCELERATION * Math.min(a, b);
        return dt * Math.min(forceFactor, cap / Math.sqrt(r2));
    }

    static double circularRelativeSpeed(double r2, double a, double b) {
        double softened = r2 + SOFTENING * SOFTENING;
        return Math.sqrt(G * (a + b) * r2 / (softened * Math.sqrt(softened)));
    }
}
