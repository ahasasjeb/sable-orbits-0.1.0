package lvjia.nadir.satellite;

/** Joules and watts at simulation time, independent of wall clock and tick rate. */
final class PowerBus {
    static final double JOULES_PER_IMPULSE = 0.6;
    static final double IDLE_WATTS = 1.5;
    static final double CAPACITY = 120_000;
    private static final double PANEL_WATTS = 90;
    double charge = CAPACITY;
    double generated, draw, consumed, propulsionConsumed;
    int panels;
    boolean eclipse;
    private double used;
    private long lastTick = Long.MIN_VALUE;

    void restore(double value) {
        charge = Double.isFinite(value) ? Math.clamp(value, 0, CAPACITY) : 0;
    }

    void sample(long now, int count, double flux, boolean shadow, boolean operating) {
        panels = count;
        eclipse = shadow;
        generated = shadow || !Double.isFinite(flux) ? 0 : count * PANEL_WATTS * Math.clamp(flux, 0, 2);
        if (now == lastTick) return;
        double dt = lastTick == Long.MIN_VALUE ? 0 : Math.clamp(now - lastTick, 0L, 4L) / 20.0;
        lastTick = now;
        if (dt == 0) return;
        double idle = operating ? IDLE_WATTS : 0;
        consumed += Math.min(charge + generated * dt, idle * dt);
        draw = used / dt + idle;
        used = 0;
        restore(charge + (generated - idle) * dt);
    }

    boolean spend(double joules) {
        if (!(joules >= 0 && joules <= charge)) return false;
        charge -= joules;
        used += joules;
        consumed += joules;
        return true;
    }

    // Scale the final impulse down if there is only enough energy for part of the burn.
    double supply(double joules) {
        return supply(joules, false);
    }

    double supplyThrust(double impulse) {
        return supply(JOULES_PER_IMPULSE * impulse, true);
    }

    private double supply(double joules, boolean thrust) {
        if (!(joules > 0 && Double.isFinite(joules))) return 0;
        double delivered = Math.min(charge, joules);
        spend(delivered);
        if (thrust) propulsionConsumed += delivered;
        return delivered / joules;
    }
}
