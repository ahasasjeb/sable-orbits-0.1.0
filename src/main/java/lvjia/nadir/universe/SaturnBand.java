package lvjia.nadir.universe;

import org.joml.Vector3d;

import java.util.List;

/** Visible Saturn ring bands in thousands of kilometres from the centre. */
public record SaturnBand(float inner, float outer, int tint) {
    public static final double OUTER = 140.612;
    // PDS Ring-Moon Systems, saturn_rings_table. Split at the Maxwell,
    // Cassini, Encke and Keeler gaps. Alpha approximates the optical depth.
    public static final List<SaturnBand> BANDS = List.of(
            new SaturnBand(74.491f, 87.343f, 0x399f968b),
            new SaturnBand(87.610f, 91.975f, 0x4ab4a898),
            new SaturnBand(91.975f, 99, 0xadc7b597),
            new SaturnBand(99, 104, 0xeadfceaf),
            new SaturnBand(104, 110, 0xf6f0e6cf),
            new SaturnBand(110, 116.5f, 0xdfebdabc),
            new SaturnBand(116.5f, 117.57f, 0xb4c6b49b),
            new SaturnBand(122.05f, 133.423f, 0x95dbceba),
            new SaturnBand(133.745f, 136.487f, 0xb3ddd6c8),
            new SaturnBand(136.522f, 136.77f, 0x88e8decc),
            new SaturnBand(139.826f, (float) OUTER, 0x3ad9d1c3)
    );

    public int color(double x, double z, Vector3d light, double planetRadius) {
        double mid = (inner + outer) * .5;
        double along = mid * (x * light.x + z * light.z);
        boolean shadow = along < 0 && mid * mid - along * along < planetRadius * planetRadius;
        return shadow ? (tint & 0xff000000) | 0x302e2b : tint;
    }

    public static int sample(double x, double z, Vector3d light, double planetRadius) {
        double radius = Math.sqrt(x*x + z*z);
        if (radius > OUTER) return 0;
        for (var band : BANDS) {
            if (radius < band.inner) return 0;
            if (radius <= band.outer) return band.color(x / radius, z / radius, light, planetRadius);
        }
        return 0;
    }
}
