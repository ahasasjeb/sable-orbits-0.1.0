package lvjia.nadir.imaging;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.CloudLayer;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;

class CameraFrameTest {
    private static CameraFrame frame(CameraFrame.Band band, int w, int h) {
        return new CameraFrame(band, w, h, 60, new Vector3d(), new Quaterniond(), new Vector3d(2, 0, 10));
    }

    private static CameraFrame.Cube box(double z, int color) {
        return new CameraFrame.Cube(new Vector3d(0, 0, z), new Quaterniond(), new Vector3d(1), -1, color, false);
    }

    @Test
    void opaqueCloudDeckHidesTheCoreAndDriftsWithTime() throws Exception {
        var frame = frame(CameraFrame.Band.OPTICAL, 96, 54);
        var center = new Vector3d(0, 0, -180);
        var behind = new CameraFrame.Cube(center, new Quaterniond(), new Vector3d(10), -1, 0xff0000, true);
        byte[] first = null;
        for (int tick : new int[]{0, 4000}) {
            var layers = CloudLayer.visible(Celestial.JUPITER, true, new Vector3d(center).negate(), tick);
            var cubes = new java.util.ArrayList<CameraFrame.Cube>();
            for (var layer : layers) {
                cubes.add(new CameraFrame.Cube(center, new Quaterniond(), new Vector3d(layer.radius()), layer));
            }
            var png = frame.render(cubes).png();
            cubes.add(behind);
            assertArrayEquals(png, frame.render(cubes).png());
            if (first != null) assertFalse(java.util.Arrays.equals(first, png));
            first = png;
        }
    }

    @Test
    void differentBandsOcclusionAndBounds() throws Exception {
        var colors = new HashSet<Integer>();
        for (var band : CameraFrame.Band.values()) {
            var photo = frame(band, 96, 54).render(List.of(box(-4, 0x40afff), box(-8, 0xff3333), box(5, 0xff0000)));
            int pixel = ImageIO.read(new ByteArrayInputStream(photo.png())).getRGB(48, 27);
            if (band == CameraFrame.Band.OPTICAL) assertTrue((pixel & 255) > (pixel >> 16 & 255));
            assertTrue(colors.add(pixel));
            assertEquals(48, photo.preview().getFirst().length());
            assertEquals(18, photo.preview().size());
            assertEquals(160 * 90 * 3, photo.print().length);
            int center = (45 * 160 + 80) * 3;
            int rgb = (photo.print()[center] & 255) << 16 | (photo.print()[center + 1] & 255) << 8
                    | (photo.print()[center + 2] & 255);
            assertEquals(pixel & 0xffffff, rgb);
        }
        assertThrows(IllegalArgumentException.class, () -> frame(CameraFrame.Band.OPTICAL, 6145, 3456));
        assertThrows(IllegalArgumentException.class, () -> frame(CameraFrame.Band.OPTICAL, 6144, 3457));
    }

    @Test
    void sixKOpticalExposureRoundTrips() throws Exception {
        var planet = new CameraFrame.Cube(new Vector3d(0, 0, -3), new Quaterniond().rotateY(0.3),
                new Vector3d(0.7), Celestial.EARTH.ordinal(), 0, false);
        var photo = frame(CameraFrame.Band.OPTICAL, 6144, 3456).render(List.of(planet));
        var image = ImageIO.read(new ByteArrayInputStream(photo.png()));
        assertEquals(6144, image.getWidth());
        assertEquals(3456, image.getHeight());
        assertNotEquals(image.getRGB(0, 0), image.getRGB(3072, 1728));
    }

    @Test
    void looksUpCorrectSkyTexelInAllSixDirections() throws Exception {
        double u = 0.267, v = 0.479;
        double[][] directions = {{u, -v, 1}, {1, -v, -u}, {-u, -v, -1}, {-1, -v, u}, {u, 1, v}, {u, -1, -v}};
        try (var input = getClass().getResourceAsStream("/assets/sable_orbits/textures/space/milky_way.png")) {
            var atlas = ImageIO.read(input);
            int side = atlas.getWidth() / 6;
            for (int face = 0; face < 6; face++) {
                double[] d = directions[face];
                var q = new Quaterniond().rotationTo(0, 0, -1, d[0], d[1], d[2]);
                var frame = new CameraFrame(CameraFrame.Band.OPTICAL, 1, 1, 150, new Vector3d(), q, new Vector3d());
                var png = frame.render(List.of()).png();
                int expected = atlas.getRGB(side * face + (int) ((1 + u) * side / 2), (int) ((1 + v) * side / 2));
                assertEquals(expected & 0xffffff, ImageIO.read(new ByteArrayInputStream(png)).getRGB(0, 0) & 0xffffff);
            }
        }
    }

    @Test
    void intersectingObjectIsKeptWhenItsCenterIsOutsideFrustum() throws Exception {
        var frame = frame(CameraFrame.Band.DEPTH, 101, 65);
        var edge = new CameraFrame.Cube(new Vector3d(3, 0, -4), new Quaterniond(), new Vector3d(1), -1, 0, false);
        var photo = frame.render(List.of(edge));
        var image = ImageIO.read(new ByteArrayInputStream(photo.png()));
        assertNotEquals(0, image.getRGB(100, 32) & 255);
        assertEquals(0, image.getRGB(50, 32) & 255);
        assertEquals(0, image.getRGB(100, 64) & 255);
    }

    @Test
    void pngWriterRejectsUnfinishedAndExtraRows() throws Exception {
        try (var encoder = new PngWriter(1, 1)) {
            assertThrows(IllegalStateException.class, encoder::finish);
            encoder.writeRow(new int[]{0, 0xff0077}, 1);
            assertThrows(IllegalStateException.class, () -> encoder.writeRow(new int[1], 0));
            var image = ImageIO.read(new ByteArrayInputStream(encoder.finish()));
            assertEquals(0xff0077, image.getRGB(0, 0) & 0xffffff);
            assertThrows(IllegalStateException.class, encoder::finish);
        }
    }
}
