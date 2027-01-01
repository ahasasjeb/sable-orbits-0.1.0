package lvjia.nadir.satellite;

import org.joml.Vector3dc;

/** One independent co-rotating position per game tick. Rapier's individual
 * corrective/contact impulses are not a measurement of surface drift. */
final class TouchdownWindow {
    private long last = -1, start = -1;
    private int tight;
    private double x, y, z;
    private boolean supported;

    boolean sample(long now, double gap, double lateral, Vector3dc local) {
        if (now == last) return supported; // physics substeps are not independent observations
        if (start >= 0 && (now < last || now-last > 2)) reset();
        last = now;
        // Outside a real contact skin, on penetrated geometry, or off the pad:
        // reacquire rather than counting previous good samples.
        if (!(gap >= -.062 && gap <= .075 && lateral <= .42) || !local.isFinite()) {
            reset(); return false;
        }
        if (start < 0 || local.distanceSquared(x,y,z) > .15*.15) {
            start=now; x=local.x(); y=local.y(); z=local.z(); tight=0; supported=false;
        }
        if (Math.abs(gap) <= .016) tight++;
        // More than a transient pass through the contact skin; at least four
        // tight measurements with the measured body remaining in the same cell.
        supported = now-start>=35 && tight>=4;
        return supported;
    }

    void reset() { start=-1; tight=0; supported=false; }
}
