package lvjia.nadir.satellite;

import lvjia.nadir.universe.Celestial;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** The fixed X shaft and the turning Z pin meet at (8, 6.5, 8) in model pixels. */
public final class SolarTracking {
    public static final float HEIGHT = 6.5f / 16;
    public static final float OFFSET = HEIGHT - 0.5f;
    static final Angles FLAT = new Angles(0, 0);
    static final Panels REST = new Panels(FLAT, FLAT);

    public record Panels(Angles left, Angles right) {
        public Angles wing(int x) {
            return x < 0 ? left : right;
        }
    }

    /** Degrees in the satellite's local frame, applied in the same order as the natural tracker. */
    public record Angles(float pitch, float tilt) {
        public Quaterniond rotation() {
            return new Quaterniond().rotateX(Math.toRadians(pitch)).rotateZ(Math.toRadians(tilt));
        }

        double incidence(Vector3d towardSun) {
            if (towardSun.lengthSquared() < 1e-12) return 0;
            var normal = rotation().transform(new Vector3d(0, 1, 0));
            return Math.clamp(normal.dot(towardSun) / towardSun.length(), 0, 1);
        }
    }

    private SolarTracking() {}

    public static double irradiance(double distanceSquared) {
        return Celestial.AU * Celestial.AU / Math.max(1, distanceSquared);
    }

    // Resolve the Sun in the craft frame first. The local +Y face is the collector.
    public static Quaternionf orientation(Vector3d sun, Vector3d core, Quaternionf craft, int wing) {
        if (sun == null) return new Quaternionf();
        Vector3d direction = sun.sub(core, new Vector3d());
        craft.transformInverse(direction);
        direction.sub(wing, OFFSET, 0);
        return new Quaternionf(aim(direction).rotation());
    }

    static Angles aim(Vector3d direction) {
        if (!direction.isFinite() || direction.lengthSquared() < 1e-12) return FLAT;
        double yz = Math.hypot(direction.y, direction.z);
        double pitch = yz < 1e-9 ? 0 : Math.atan2(direction.z, direction.y);
        double tilt = Math.atan2(-direction.x, yz);
        // Near a half turn the float half-angle sine can round to one and lose the tilt.
        return new Angles((float) Math.toDegrees(pitch), (float) Math.toDegrees(tilt));
    }
}
