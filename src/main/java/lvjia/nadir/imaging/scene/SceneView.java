package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A shutter-time pose (including Sable's storage-space pivot) and a conservative sensor frustum. */
final class SceneView {
    static final class Pose {
        final Vector3d position, pivot, scale;
        final Quaterniond rotation;
        final double largestScale;
        Pose(Pose3dc pose) {
            position = pose == null ? new Vector3d() : new Vector3d(pose.position());
            pivot = pose == null ? new Vector3d() : new Vector3d(pose.rotationPoint());
            scale = pose == null ? new Vector3d(1) : new Vector3d(pose.scale());
            rotation = pose == null ? new Quaterniond() : new Quaterniond(pose.orientation()).normalize();
            largestScale = Math.max(Math.abs(scale.x), Math.max(Math.abs(scale.y), Math.abs(scale.z)));
        }
        Vector3d world(double x, double y, double z) {
            return rotation.transform(new Vector3d(x, y, z).sub(pivot).mul(scale)).add(position);
        }
        Vector3d half(double x, double y, double z) {
            return new Vector3d(x, y, z).mul(scale).absolute();
        }
    }

    private final Vector3d eye;
    private final Quaterniond inverse;
    private final int width, height;
    private final double focal, slopeX, slopeY, planeX, planeY;

    SceneView(Vector3d eye, Quaterniond orientation, int width, int height, double fov) {
        this.eye = new Vector3d(eye);
        inverse = new Quaterniond(orientation).normalize().conjugate();
        this.width = width;
        this.height = height;
        slopeX = Math.tan(Math.toRadians(fov * 0.5));
        focal = width * 0.5 / slopeX;
        slopeY = height * 0.5 / focal;
        planeX = Math.hypot(1, slopeX);
        planeY = Math.hypot(1, slopeY);
    }

    Vector3d localEye(Pose pose) {
        return pose.rotation.transformInverse(eye.sub(pose.position, new Vector3d())).div(pose.scale).add(pose.pivot);
    }

    double focalPixels() { return focal; }
    Quaterniond orientation() { return new Quaterniond(inverse).conjugate(); }

    boolean visible(Vector3d center, double radius) {
        var p = inverse.transform(new Vector3d(center).sub(eye));
        double d = -p.z;
        if (d + radius < 0.001 || Math.abs(p.x) - d * slopeX > radius * planeX
                || Math.abs(p.y) - d * slopeY > radius * planeY) return false;
        // A small distant object can still hit a pixel. Only discard it when its circumscribed
        // box provably misses every actual pixel centre on at least one axis.
        if (d <= radius || focal * radius >= d) return true;
        return spansPixel(p.x, d, radius, width) && spansPixel(-p.y, d, radius, height);
    }
    private boolean spansPixel(double x, double d, double r, int size) {
        double a = x - r, b = x + r;
        double min = size * 0.5 + focal * a / (a < 0 ? d - r : d + r);
        double max = size * 0.5 + focal * b / (b < 0 ? d + r : d - r);
        return Math.max(0, Math.ceil(min - 0.50000001)) <= Math.min(size - 1, Math.floor(max - 0.49999999));
    }
}
