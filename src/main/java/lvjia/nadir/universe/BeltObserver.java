package lvjia.nadir.universe;

import org.joml.Vector3d;

/** Wake the existing dormant rock before a fast craft sweeps past it between belt updates. */
record BeltObserver(Vector3d position, Vector3d velocity) {
    boolean near(Vector3d p, Vector3d motion, double distanceSquared) {
        double x = p.x - position.x, y = p.y - position.y, z = p.z - position.z;
        if (x*x + y*y + z*z <= distanceSquared) return true;
        if ((velocity == null || velocity.lengthSquared() <= 48 * 48) && motion.lengthSquared() <= 48 * 48)
            return false; // preserve the ordinary slow wake range
        double vx = (velocity == null ? 0 : velocity.x) - motion.x;
        double vy = (velocity == null ? 0 : velocity.y) - motion.y;
        double vz = (velocity == null ? 0 : velocity.z) - motion.z;
        // The next belt update is normally four ticks away; leave one extra tick for registration.
        double t = Math.clamp((x*vx + y*vy + z*vz) / Math.max(1e-12,vx*vx + vy*vy + vz*vz), 0, .25);
        return Vector3d.lengthSquared(x-vx*t,y-vy*t,z-vz*t) <= distanceSquared;
    }
}
