package lvjia.nadir.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Fine steering and square framing at the physical satellite pupil. */
record Telescope(String target, Quaterniond orientation, double distance, double radius) {
    private static final double ACQUISITION_COSINE = Math.cos(Math.toRadians(1));

    static Telescope aim(String target, Vector3d eye, Quaterniond attitude, Vector3d center, double side) {
        var axis = attitude.transform(new Vector3d(0, 0, -1));
        var ray = center.sub(eye, new Vector3d());
        double distance = ray.length();
        double radius = Math.sqrt(3) * side * .5;
        if (distance <= radius) throw new IllegalArgumentException("Too close to frame telescope target");
        ray.div(distance);
        if (axis.dot(ray) < ACQUISITION_COSINE) throw new IllegalArgumentException("Telescope not aligned");
        var aligned = new Quaterniond().rotationTo(axis, ray).mul(attitude).normalize();
        return new Telescope(target, aligned, distance, radius);
    }

    double fov() {
        // Leave a margin even when the cube presents a diagonal to the camera.
        double slope = radius / Math.sqrt(distance * distance - radius * radius);
        return 2 * Math.toDegrees(Math.atan(slope / .85));
    }

    int countVisible(float[] depth, int size) {
        // The lens points along -Z. Only accept actual opaque hits in the
        // target's depth interval, excluding the background and nearer hulls.
        float near = (float) (distance - radius);
        float far = (float) (distance + radius);
        int count = 0;
        for (int i = 0; i < size; i++) {
            if (depth[i] >= near && depth[i] <= far) count++;
        }
        return count;
    }
}
