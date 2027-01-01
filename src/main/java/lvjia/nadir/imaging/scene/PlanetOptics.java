package lvjia.nadir.imaging.scene;

import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SaturnBand;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.CloudLayer;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.List;

/** Freeze sky geometry at the shutter along with the voxels. Each optical
 * overlay participates in the same per-pixel depth and transparency tests. */
final class PlanetOptics {
    private PlanetOptics() {}

    static void atmosphere(SceneView view, SceneView.Pose pose, Celestial type, boolean terrain,
                           Vector3d eye, Vector3d center, Vector3d sun, long tick, float thunder, List<CameraFrame.Cube> out) {
        double half = (terrain ? type.width() : type.side) * .5;
        double distance = eye.distance(center);
        double radius = half + Atmosphere.hazeHeight(type, terrain);
        double extent = type == Celestial.SATURN ? SaturnBand.OUTER : Math.sqrt(3) * radius;
        if (!view.visible(center, extent * pose.largestScale)) return;
        var localEye = pose.rotation.transformInverse(eye.sub(center, new Vector3d())).div(pose.scale);
        var light = pose.rotation.transformInverse(sun.sub(center, new Vector3d())).normalize();
        for (var layer : CloudLayer.visible(type, terrain, localEye, tick, thunder)) {
            double r = layer.radius();
            var size = pose.half(r, r, r);
            if (view.visible(center, size.length())) out.add(new CameraFrame.Cube(center, pose.rotation, size, layer));
        }
        if (type == Celestial.SATURN && SaturnBand.OUTER * view.focalPixels() >= 2 * distance) {
            // Face +Y of the thin carrier lies exactly in the equatorial plane.
            double outer = SaturnBand.OUTER;
            var plane = pose.rotation.transform(new Vector3d(0, -.5, 0)).add(center);
            out.add(new CameraFrame.Cube(plane, pose.rotation, new Vector3d(outer, .5, outer), 1 << 4,
                    (face, u, v) -> SaturnBand.sample((2*u-1)*outer, (2*v-1)*outer, light, half)));
        }
        var limb = Atmosphere.limb(type, terrain, distance, view.focalPixels());
        if (limb == null) return;
        var direction = light.get(new Vector3f());
        for (int i = 1; i < limb.bands(); i++) {
            double r = limb.radius(i);
            int front = CloudLayer.facing(localEye, r);
            if (front == 0) break;
            var alpha = new int[8];
            for (int corner = 0; corner < 8; corner++) alpha[corner] = limb.alpha(i, corner, direction);
            out.add(new CameraFrame.Cube(center, pose.rotation, pose.half(r, r, r), CameraFrame.ALL_FACES ^ front,
                    CameraFrame.gradient(limb.color(), alpha)));
        }
    }

    static void corona(SceneView view, Vector3d center, double side, double distance, List<CameraFrame.Cube> out) {
        if (distance <= side * .9 || side * view.focalPixels() < 1.5 * distance) return;
        double outer = .5 * side * (1 + 8 * .36);
        if (!view.visible(center, outer)) return;
        var rotation = view.orientation();
        var plane = rotation.transform(new Vector3d(0, 0, -.5)).add(center);
        out.add(new CameraFrame.Cube(plane, rotation, new Vector3d(outer, outer, .5), 1, (face, u, v) -> {
            double x = 2*u - 1, y = 2*v - 1;
            double radius = outer * Math.sqrt(x*x + y*y);
            if (radius < side * .5 || radius >= outer) return 0;
            double t = (outer - radius) / (outer - side * .5);
            return 0xff983b | (int) (208 * t * t * t) << 24;
        }));
    }
}
