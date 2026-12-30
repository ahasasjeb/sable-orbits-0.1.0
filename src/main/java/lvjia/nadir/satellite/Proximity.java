package lvjia.nadir.satellite;

import org.joml.Vector3d;

import java.util.UUID;

/** Four-second linear sweep. Reuse scratch space even when scanning both belts. */
public final class Proximity {
    static final double HORIZON_SECONDS = 4;
    static final double SAFETY_MARGIN = 0.75;
    private final Vector3d relative = new Vector3d(), speed = new Vector3d();
    private final Vector3d origin = new Vector3d(), velocity = new Vector3d();
    public final Vector3d escape = new Vector3d();
    double clearance, eta;
    UUID threat;
    private double hull;

    public void reset(Vector3d position, Vector3d velocity, double hull) {
        origin.set(position);
        this.velocity.set(velocity);
        this.hull = hull;
        threat = null;
        eta = HORIZON_SECONDS;
        clearance = Double.MAX_VALUE;
        escape.zero();
    }

    public void check(UUID id, Vector3d position, Vector3d motion, double radius) {
        relative.set(origin).sub(position);
        speed.set(velocity).sub(motion);
        double dot = relative.dot(speed);
        // Already moving clear, or unable to reach the margin before the closest threat.
        if (dot > 0.1) return;
        double safe = radius + hull + SAFETY_MARGIN;
        double speed2 = speed.lengthSquared();
        if (relative.lengthSquared() > 2 * (safe * safe + speed2 * eta * eta)) return;
        double t = Math.clamp(-dot / Math.max(1e-9, speed2), 0, HORIZON_SECONDS);
        if (t > eta) return;
        relative.fma(t, speed);
        if (!(relative.lengthSquared() < safe * safe)) return;
        double margin = relative.length() - safe;
        if (t == eta && margin >= clearance) return;
        threat = id;
        eta = t;
        clearance = margin;
        // A head-on pass has no preferred side. Choose a stable perpendicular.
        if (relative.lengthSquared() < 1e-6) {
            if (speed.lengthSquared() < 1e-6) relative.set(0, 1, 0);
            else relative.set(Math.abs(speed.y) < speed.length() * 0.9 ? 0 : 1, 1, 0).orthogonalize(speed);
        }
        escape.set(relative).normalize();
    }
}
