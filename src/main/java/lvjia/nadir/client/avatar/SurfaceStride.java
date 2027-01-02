package lvjia.nadir.client.avatar;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Presentation in the supporting plot's frame. No world XZ projection or world yaw near a pole. */
final class SurfaceStride {
    private final Vector3d last = new Vector3d(), up = new Vector3d(0, 1, 0), forward = new Vector3d(0, 0, 1);
    private final Quaterniond previous = new Quaterniond(), current = new Quaterniond();
    private boolean ready;

    void reset() { ready = false; }

    double sample(Vector3dc point, Vector3dc normal, Vector3dc look, boolean swinging) {
        Vector3d facing = tangent(look, normal);
        Vector3d delta = new Vector3d(point).sub(last);
        boolean discontinuity = !ready || delta.lengthSquared() > 4;
        last.set(point);
        if (discontinuity) {
            if (facing.lengthSquared() < 1e-10) facing.orthogonalize(normal);
            forward.set(facing).normalize();
        } else {
            // Transport the old heading across a rounded ridge without picking a new chart north.
            new Quaterniond().rotationTo(up, normal).transform(forward);
            forward.set(tangent(forward, normal)).normalize();
        }
        up.set(normal);
        Vector3d step = tangent(delta, normal);
        double distance = discontinuity ? 0 : step.length();
        if (facing.lengthSquared() >= 1e-10) {
            facing.normalize();
            Vector3d goal = distance > .05 ? new Vector3d(step).normalize() : new Vector3d(forward);
            // Walking backwards shouldn't turn the model away from its own camera.
            if (goal.dot(facing) < Math.cos(Math.toRadians(95))) goal.negate();
            if (swinging) goal.set(facing);
            turnToward(goal, .3);
            double difference = signed(forward, facing, up);
            double max = Math.toRadians(50); // default vanilla head / body constraint
            rotate(difference - Math.clamp(difference, -max, max));
        }
        previous.set(current);
        var right = up.cross(forward, new Vector3d()).normalize();
        current.setFromNormalized(new Matrix3d().setColumn(0, right).setColumn(1, up).setColumn(2, forward));
        if (discontinuity) previous.set(current);
        ready = true;
        return distance;
    }

    Quaterniond orientation(float partial) { return previous.slerp(current, partial, new Quaterniond()); }

    private static Vector3d tangent(Vector3dc v, Vector3dc up) {
        return new Vector3d(v).fma(-v.dot(up), up);
    }
    private static double signed(Vector3dc a, Vector3dc b, Vector3dc up) {
        return Math.atan2(a.cross(b, new Vector3d()).dot(up), Math.clamp(a.dot(b), -1, 1));
    }
    private void turnToward(Vector3dc direction, double amount) { rotate(signed(forward, direction, up) * amount); }
    private void rotate(double angle) { forward.rotateAxis(angle, up.x, up.y, up.z); }
}
