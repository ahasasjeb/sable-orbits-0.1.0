package dev.sableorbits.universe;

import org.joml.Vector3d;

/** The unrounded drift and unconsumed kick belong to a plot, including while it's being saved. */
public final class OrbitPrecision {
    public interface Plot {
        OrbitPrecision sableOrbits$motion();
        void sableOrbits$motion(OrbitPrecision motion);
    }

    final Vector3d position;
    final Vector3d velocity;
    final Vector3d remainder = new Vector3d();

    OrbitPrecision(Vector3d position, Vector3d velocity) {
        this.position = new Vector3d(position);
        this.velocity = new Vector3d(velocity);
    }

    void kick(Vector3d impulse, double mass) {
        impulse.fma(mass, remainder);
        velocity.fma(1 / mass, impulse);
    }

    private static double ulp(Vector3d vector) {
        return Math.ulp((float) vector.get(vector.maxComponent()));
    }

    // Return true only when a small drift has accumulated to a visible engine increment.
    boolean finish(Vector3d actual, Vector3d speed, double dt, int iterations) {
        velocity.sub(speed, remainder);
        if (!remainder.isFinite() || remainder.length() > 2 * ulp(speed)) remainder.zero();
        velocity.set(speed);
        position.fma(dt, speed).fma(dt, remainder);
        double unit = ulp(actual);
        double error = position.distance(actual);
        if (!Double.isFinite(error) || error > unit * (iterations + 2)) {
            // A collision, teleport or a shifted centre of mass takes priority.
            position.set(actual);
            return false;
        }
        return error > Math.max(0.0001, unit);
    }

    public long[] encode() {
        long[] data = new long[9];
        for (int i = 0; i < 3; i++) {
            data[i] = Double.doubleToRawLongBits(position.get(i));
            data[3 + i] = Double.doubleToRawLongBits(velocity.get(i));
            data[6 + i] = Double.doubleToRawLongBits(remainder.get(i));
        }
        return data;
    }

    public static OrbitPrecision restore(long[] data, Vector3d actual, Vector3d speed) {
        if (data.length != 9 || !actual.isFinite() || !speed.isFinite()) return null;
        var state = new OrbitPrecision(actual, speed);
        for (int i = 0; i < 3; i++) {
            state.position.setComponent(i, Double.longBitsToDouble(data[i]));
            state.velocity.setComponent(i, Double.longBitsToDouble(data[3 + i]));
            state.remainder.setComponent(i, Double.longBitsToDouble(data[6 + i]));
        }
        // Never replay a stale kick after a command edited velocity between physics and save.
        if (!state.position.isFinite() || !state.velocity.isFinite() || !state.remainder.isFinite()
                || state.position.distance(actual) > Math.max(0.0001, 2 * ulp(actual))
                || state.velocity.distance(speed) > 2 * ulp(speed)
                || state.remainder.length() > 2 * ulp(speed)) return null;
        return state;
    }
}
