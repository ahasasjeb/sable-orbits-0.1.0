package lvjia.nadir.world;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.io.InputStream;

/** A square patch of the vanilla cloud grid on each face of Earth. */
public final class EarthClouds {
    public static final int CELLS = 40;
    public static final double HEIGHT = 11;
    public static final double TOP = lvjia.nadir.universe.Celestial.EARTH.width() * .5 + HEIGHT;
    public static final double CELL = 2 * TOP / CELLS;
    public static final float SCALE = (float) (CELL / 12);
    public static final int PERIOD = 256 * 400;
    public static final String SHARED = "textures/space/earth_clouds.png";

    // Vanilla wind is 0.03 blocks per tick, one texture cell per 12 blocks.
    public static double u(int face, double phase) {
        return (face * 42 + 3) / 256.0 + phase;
    }

    public static double v(int face) {
        return (face * 37 + 4.33) / 256.0;
    }

    // Integrated servers can use the client's installed cloud resource. A
    // dedicated server and its clients both use the bundled square-cell mask.
    private static volatile EarthClouds local;

    public static void loadLocal(InputStream stream) throws IOException {
        local = new EarthClouds(stream);
    }

    public static EarthClouds snapshot() {
        var installed = local;
        return installed == null ? Shared.MASK : installed;
    }

    private static final class Shared {
        static final EarthClouds MASK = read();

        static EarthClouds read() {
            try (var stream = EarthClouds.class.getResourceAsStream("/assets/sable_orbits/" + SHARED)) {
                return new EarthClouds(stream);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot load Earth clouds", e);
            }
        }
    }

    private final int width, height;
    private final int[] pixels;

    private EarthClouds(InputStream stream) throws IOException {
        var image = ImageIO.read(stream);
        width = image.getWidth();
        height = image.getHeight();
        pixels = image.getRGB(0, 0, width, height, null, 0, width);
    }

    public int sample(int face, double phase, double x, double y) {
        double u = u(face, phase) + x * CELLS / 256;
        double v = v(face) + y * CELLS / 256;
        int column = (int) ((u - Math.floor(u)) * width);
        int row = (int) ((v - Math.floor(v)) * height);
        return pixels[row * width + column];
    }
}
