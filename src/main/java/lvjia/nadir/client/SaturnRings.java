package lvjia.nadir.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.SaturnBand;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** Annuli in Saturn's equatorial plane, in thousands of kilometres from its centre. */
final class SaturnRings {
    static final double OUTER = SaturnBand.OUTER;
    private static final int SEGMENTS = 192;
    private static final float[] X = new float[SEGMENTS + 1];
    private static final float[] Z = new float[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = Math.TAU * i / SEGMENTS;
            X[i] = (float) Math.cos(angle);
            Z[i] = (float) Math.sin(angle);
        }
    }

    private SaturnRings() {}

    static void draw(BufferBuilder mesh, SkyProjection lens, Entry saturn, Vector3d sun, boolean tracked) {
        double distance = lens.distance(saturn);
        double pixels = OUTER * lens.focalPixels / distance;
        if (pixels < 2 || !lens.visible(saturn, distance, OUTER)) return;
        Matrix4f plane = lens.transform(saturn, tracked ? 1 : lens.scale(distance, OUTER)).rotate(saturn.rotation());
        Vector3d light = saturn.rotation().transformInverse(sun.sub(saturn.center(), new Vector3d())).normalize();
        double radius = saturn.side() * 0.5;
        int stride = pixels > 100 ? 1 : 4;
        for (var band : SaturnBand.BANDS) {
            for (int i = 0; i < SEGMENTS; i += stride) {
                int color = band.color(X[i], Z[i], light, radius);
                vertex(mesh, plane, i, band.inner(), color);
                vertex(mesh, plane, i, band.outer(), color);
                vertex(mesh, plane, i + stride, band.outer(), color);
                vertex(mesh, plane, i + stride, band.inner(), color);
            }
        }
    }

    private static void vertex(BufferBuilder mesh, Matrix4f plane, int i, float radius, int color) {
        mesh.addVertex(plane, X[i] * radius, 0, Z[i] * radius).setColor(color);
    }
}
