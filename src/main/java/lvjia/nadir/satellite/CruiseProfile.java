package lvjia.nadir.satellite;

/** Commanded speeds, not limits on the rigid body's actual velocity. */
final class CruiseProfile {
    static final int LOCAL_CONTROL_LIMIT = 48;
    static final int MAX_SPEED = 2048;
    private static final double LOCAL_RANGE = 8192;
    private static final double CRUISE_SECONDS = 3600;
    private static final double DRIVE_BUDGET = 0.8;

    private CruiseProfile() {}

    /** Choose once per order. The guidance loop separately limits approach speed for braking. */
    static double automatic(double mass, double distance, double closing, double availableJoules) {
        // Ideal short rest-to-rest trip: 2*k*m*v for acceleration + braking, P*distance/v for avionics.
        double impulseCost = 2 * PowerBus.JOULES_PER_IMPULSE * mass;
        double economical = Math.sqrt(PowerBus.IDLE_WATTS * distance / impulseCost);
        double local = Math.clamp(Math.max(closing, economical), 3, 12);
        if (distance <= LOCAL_RANGE) return local;

        // On long transfers trade some impulse for a shorter trip, instead of forcing a 12 block/s cruise.
        // The nominal hour covers the extra distance at cruise only; acceleration and arrival take time too.
        double fast = Math.max(closing, local + (distance - LOCAL_RANGE) / CRUISE_SECONDS);
        // Don't select a fast leg that would consume the entire battery just getting up to speed and back.
        // Ideal from rest, excluding idle load, solar generation, steering, gravity and target acceleration.
        double affordable = DRIVE_BUDGET * availableJoules / impulseCost;
        return Math.clamp(Math.min(fast, affordable), local, MAX_SPEED);
    }
}
