package lvjia.nadir.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import lvjia.nadir.network.SystemSnapshot.Entry;
import org.joml.Matrix4f;
import org.joml.Vector3d;

/** Annuli in Saturn's equatorial plane, in thousands of kilometres from its centre. */
final class SaturnRings {
    static final double OUTER = 140.612;
    private static final int SEGMENTS = 192;
    private static final float[] X = new float[SEGMENTS + 1];
    private static final float[] Z = new float[SEGMENTS + 1];

    private record Band(float inner, float outer, int tint) {}

    // PDS Ring-Moon Systems, saturn_rings_table. Split at the Maxwell,
    // Cassini, Encke and Keeler gaps. Alpha approximates the optical depth.
    private static final Band[] BANDS = {
            new Band(74.491f, 87.343f, 0x399f968b),
            new Band(87.610f, 91.975f, 0x4ab4a898),
            new Band(91.975f, 99, 0xadc7b597),
            new Band(99, 104, 0xeadfceaf),
            new Band(104, 110, 0xf6f0e6cf),
            new Band(110, 116.5f, 0xdfebdabc),
            new Band(116.5f, 117.57f, 0xb4c6b49b),
            new Band(122.05f, 133.423f, 0x95dbceba),
            new Band(133.745f, 136.487f, 0xb3ddd6c8),
            new Band(136.522f, 136.77f, 0x88e8decc),
            new Band(139.826f, (float) OUTER, 0x3ad9d1c3)
    };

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
        for (Band band : BANDS) {
            double mid = (band.inner + band.outer) * 0.5;
            for (int i = 0; i < SEGMENTS; i += stride) {
                // Project Saturn's shadow down the incident solar rays.
                double along = mid * (X[i] * light.x + Z[i] * light.z);
                boolean shadow = along < 0 && mid * mid - along * along < radius * radius;
                int color = shadow ? (band.tint & 0xff000000) | 0x302e2b : band.tint;
                vertex(mesh, plane, i, band.inner, color);
                vertex(mesh, plane, i, band.outer, color);
                vertex(mesh, plane, i + stride, band.outer, color);
                vertex(mesh, plane, i + stride, band.inner, color);
            }
        }
    }

    private static void vertex(BufferBuilder mesh, Matrix4f plane, int i, float radius, int color) {
        mesh.addVertex(plane, X[i] * radius, 0, Z[i] * radius).setColor(color);
    }
}
