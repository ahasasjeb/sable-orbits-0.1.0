package lvjia.nadir.client;

import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.Celestial;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Rebase in doubles before projecting the solar system into Minecraft's depth buffer. */
final class SkyProjection {
    final Matrix4f view;
    final Quaternionf billboard;
    final Vec3 eye;
    final double focalPixels;
    final double far;
    private final double knee;
    private final double depthPerLog;
    private final FrustumIntersection frustum;

    SkyProjection(Matrix4f view, Matrix4f projection, Vec3 eye, Quaternionf billboard, int height, double far) {
        this.view = view;
        this.eye = eye;
        this.billboard = billboard;
        this.far = far;
        focalPixels = height * Math.abs(projection.m11()) * 0.5;
        frustum = new FrustumIntersection(new Matrix4f(projection).mul(view));
        knee = far * 0.25;
        depthPerLog = far * 0.55 / Math.log(30_000_000 / knee);
    }

    double distance(Entry body) {
        return body.center().distance(eye.x, eye.y, eye.z);
    }

    // Keep nearby blocks at normal depth. Beyond that, preserve front-to-back
    // order for eclipses and leave room for the entire object, including rings.
    double scale(double distance, double radius) {
        double depth = distance > knee ? knee + depthPerLog * Math.log(distance / knee) : Math.max(0.5, distance);
        return Math.min(depth / Math.max(distance, 1e-12), far * 0.95 / Math.max(distance + radius, 1e-12));
    }

    static double width(Entry body, double distance) {
        return body.vanilla() ? body.type().diameter() : body.type().opticalWidth(body.side(), distance);
    }

    static double extent(Entry body, double distance) {
        if (body.type() == Celestial.SATURN) return SaturnRings.OUTER;
        return width(body, distance) * (Math.sqrt(3) * 0.5);
    }

    boolean visible(Entry body, double distance, double radius) {
        double scale = scale(distance, radius);
        Vector3d p = body.center();
        return frustum.testSphere((float) ((p.x - eye.x) * scale), (float) ((p.y - eye.y) * scale),
                (float) ((p.z - eye.z) * scale), (float) (radius * scale));
    }

    Matrix4f relative(Entry body, double distance, double radius) {
        return transform(body, scale(distance, radius));
    }

    Matrix4f transform(Entry body, double scale) {
        Vector3d p = body.center();
        return new Matrix4f(view).translate((float) ((p.x - eye.x) * scale), (float) ((p.y - eye.y) * scale),
                (float) ((p.z - eye.z) * scale)).scale((float) scale);
    }

    boolean unresolved(Entry body, double distance) {
        return width(body, distance) * focalPixels < 1.5 * distance;
    }

    // Approximate reflected visible flux with a Lambert phase curve. The
    // reference Sun and geometric albedos are from the NASA / JPL fact sheets.
    static double magnitude(Celestial type, double lightDistance, double distance, double phaseCosine) {
        if (type == Celestial.SUN) return -26.74 + 5 * Math.log10(distance / Celestial.AU);
        double alpha = Math.acos(Math.clamp(phaseCosine, -1, 1));
        double phase = (Math.sin(alpha) + (Math.PI - alpha) * Math.cos(alpha)) / Math.PI;
        double albedo = switch (type) {
            case MERCURY -> 0.106;
            case VENUS -> 0.65;
            case EARTH -> 0.367;
            case MARS -> 0.15;
            case JUPITER -> 0.52;
            case SATURN -> 0.47;
            case URANUS -> 0.51;
            case NEPTUNE -> 0.41;
            case PLUTO -> 0.62;
            case CERES -> 0.09;
            case ERIS -> 0.84;
            default -> 0.12;
        };
        double apparentRadius = 0.5 * type.diameter() / distance;
        double sunlight = Celestial.AU / lightDistance;
        double flux = phase * albedo * apparentRadius * apparentRadius * sunlight * sunlight;
        return -26.74 - 2.5 * Math.log10(Math.max(flux, 1e-30));
    }
}
