package lvjia.nadir.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CameraVisibilityTest {
    private static CameraFrame.Cube box(double z, int tint, float opacity, int faces) {
        return new CameraFrame.Cube(new Vector3d(0, 0, z), new Quaterniond(), new Vector3d(1),
                -1, tint, true, opacity, faces);
    }

    private static int[] image(CameraFrame.Band band, int w, int h, List<CameraFrame.Cube> cubes) throws Exception {
        return image(band, w, h, new Vector3d(), cubes);
    }

    private static int[] image(CameraFrame.Band band, int w, int h, Vector3d eye,
                               List<CameraFrame.Cube> cubes) throws Exception {
        var frame = new CameraFrame(band, w, h, 60, eye, new Quaterniond(), new Vector3d(0, 0, 10));
        var image = ImageIO.read(new ByteArrayInputStream(frame.render(cubes).png()));
        return image.getRGB(0, 0, w, h, null, 0, w);
    }

    private static int center(int[] pixels, int w, int h) {
        return pixels[(h / 2) * w + w / 2] & 0xffffff;
    }

    @Test
    void transparentSurfacesSortByPixelDistanceAndRespectOpaqueOcclusion() throws Exception {
        var red = box(-3, 0xff0000, 0.5f, 1);
        var green = box(-5, 0x00ff00, 0.5f, 1);
        var blue = box(-8, 0x0000ff, 1, CameraFrame.ALL_FACES);
        var render = image(CameraFrame.Band.OPTICAL, 64, 64, List.of(red, green, blue));
        assertEquals(0x804040, center(render, 64, 64));
        assertArrayEquals(render, image(CameraFrame.Band.OPTICAL, 64, 64, List.of(blue, green, red)));
        var foreground = box(-2, 0xffff00, 1, CameraFrame.ALL_FACES);
        assertEquals(0xffff00, center(image(CameraFrame.Band.OPTICAL, 64, 64,
                List.of(red, green, blue, foreground)), 64, 64));
    }

    @Test
    void transparentCubeHasTwoSurfacesAndMaskRemovesHiddenFaces() throws Exception {
        var blue = box(-8, 0x0000ff, 1, CameraFrame.ALL_FACES);
        var closed = box(-3, 0xff0000, 0.5f, CameraFrame.ALL_FACES);
        var surface = box(-3, 0xff0000, 0.5f, 1);
        assertEquals(0xbf0040, center(image(CameraFrame.Band.OPTICAL, 64, 64, List.of(blue, closed)), 64, 64));
        assertEquals(0x800080, center(image(CameraFrame.Band.OPTICAL, 64, 64, List.of(blue, surface)), 64, 64));
    }

    @Test
    void cameraInsideVolumeDoesNotSeeTheSkyThroughOpaqueSurfaces() throws Exception {
        var opaque = box(0, 0xff0000, 1, CameraFrame.ALL_FACES);
        var transparent = box(0, 0xff0000, 0.5f, CameraFrame.ALL_FACES);
        int[] empty = image(CameraFrame.Band.OPTICAL, 64, 64, List.of());
        int[] enclosed = image(CameraFrame.Band.OPTICAL, 64, 64, List.of(opaque));
        int[] submerged = image(CameraFrame.Band.OPTICAL, 64, 64, List.of(transparent));
        for (int k = 0; k < empty.length; k++) {
            assertEquals(0xff0000, enclosed[k] & 0xffffff);
            int rgb = empty[k] & 0xffffff;
            int expected = Math.round(127.5f + ((rgb >> 16) & 255) * 0.5f) << 16
                    | Math.round(((rgb >> 8) & 255) * 0.5f) << 8
                    | Math.round((rgb & 255) * 0.5f);
            assertEquals(expected, submerged[k] & 0xffffff);
        }
    }

    @Test
    void mergedOpaqueShellRetainsItsInnerSurfacesAndExteriorOcclusion() throws Exception {
        // Same carrier geometry as the greedy section mesher: each cube contributes
        // only its outward-facing face, and no carrier contains the camera at the origin.
        var faces = List.of(
                shellFace(0, 0, 2.5, 3, 3, .5, 0x00ff00, 0),
                shellFace(2.5, 0, 0, .5, 3, 3, 0xff0000, 1),
                shellFace(0, 0, -2.5, 3, 3, .5, 0xff0000, 2),
                shellFace(-2.5, 0, 0, .5, 3, 3, 0xff0000, 3),
                shellFace(0, 2.5, 0, 3, .5, 3, 0xff0000, 4),
                shellFace(0, -2.5, 0, 3, .5, 3, 0xff0000, 5));
        int[] inside = image(CameraFrame.Band.OPTICAL, 64, 64, faces);
        for (int pixel : inside) assertEquals(0xff0000, pixel & 0xffffff);

        // From the outside the near green face must still obscure the far red face.
        assertEquals(0x00ff00, center(image(CameraFrame.Band.OPTICAL, 64, 64,
                new Vector3d(0, 0, 10), faces), 64, 64));
    }

    private static CameraFrame.Cube shellFace(double x, double y, double z, double hx, double hy, double hz,
                                              int colour, int face) {
        return new CameraFrame.Cube(new Vector3d(x, y, z), new Quaterniond(), new Vector3d(hx, hy, hz),
                -1, colour, true, 1, 1 << face);
    }

    @Test
    void depthReportsFirstSurfaceRatherThanBlendingDistances() throws Exception {
        var near = box(-3, 0xff0000, 1, 1);
        var transparent = box(-3, 0xff0000, 0.2f, 1);
        var far = box(-8, 0x00ff00, 1, CameraFrame.ALL_FACES);
        assertArrayEquals(image(CameraFrame.Band.DEPTH, 64, 64, List.of(near, far)),
                image(CameraFrame.Band.DEPTH, 64, 64, List.of(far, transparent)));
    }

    @Test
    void aLargeTransparentRegionSplitsWithoutDroppingLayers() throws Exception {
        int width = 1024, height = 64;
        var layers = new ArrayList<CameraFrame.Cube>();
        for (int i = 0; i < 17; i++) {
            layers.add(new CameraFrame.Cube(new Vector3d(0, 0, -3 - i), new Quaterniond(),
                    new Vector3d(100, 100, 0.05), -1, (i & 1) == 0 ? 0xff0000 : 0x00ff00, true, 0.05f, 1));
        }
        layers.add(new CameraFrame.Cube(new Vector3d(0, 0, -25), new Quaterniond(),
                new Vector3d(100, 100, 0.05), -1, 0x0000ff, true, 1, 1));
        // 17 * 1024 * 64 exceeds the 2^20 fragment budget in one stripe.
        int reference = center(image(CameraFrame.Band.OPTICAL, 32, 2, layers), 32, 2);
        var wide = image(CameraFrame.Band.OPTICAL, width, height, layers);
        assertEquals(reference, center(wide, width, height));
        for (int pixel : wide) assertEquals(reference, pixel & 0xffffff);
        Collections.reverse(layers);
        assertArrayEquals(wide, image(CameraFrame.Band.OPTICAL, width, height, layers));
    }

    @Test
    void lookingAlongAnOpenCabinIntersectsOnlyItsWallsEvenWhenTheyCrossThePupil() throws Exception {
        // Each wall is a single outward-facing rectangle that straddles the
        // pupil. An oblique look also puts the wall's four vertices at unequal
        // depths. Check all rays against the physical panels, not a golden PNG.
        int w = 61, h = 47;
        var walls = List.of(
                shellFace(.75, 0, -.375, .125, 2, 2.625, 0xf38a5e, 1),
                shellFace(-.75, 0, -.375, .125, 2, 2.625, 0x7890cc, 3),
                shellFace(0, .875, -.375, 2, .125, 2.625, 0xba85bb, 4),
                shellFace(0, -.875, -.375, 2, .125, 2.625, 0x51b364, 5));
        for (var pose : List.of(new Quaterniond(), new Quaterniond().rotationYXZ(.33, -.19, .27))) {
            var frame = new CameraFrame(CameraFrame.Band.OPTICAL, w, h, 74, new Vector3d(), pose, new Vector3d());
            var sky = ImageIO.read(new ByteArrayInputStream(frame.render(List.of()).png()));
            var image = ImageIO.read(new ByteArrayInputStream(frame.render(walls).png()));
            double focal = w * .5 / Math.tan(Math.toRadians(37));
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                var d = pose.transform(new Vector3d((x + .5 - w * .5) / focal, (h * .5 - y - .5) / focal, -1));
                // The first of the vertical/horizontal walls lies inside the other panel's width.
                double tx = .875 / Math.abs(d.x), ty = 1 / Math.abs(d.y);
                double z = Math.min(tx, ty) * d.z;
                boolean hit = z > -3 && z < 2.25;
                int wall = tx < ty ? (d.x > 0 ? 0 : 1) : (d.y > 0 ? 2 : 3);
                // Equal depth on a shared edge has no unique winning colour.
                if (hit && Math.abs(tx - ty) < 1e-6) continue;
                int expected = hit ? walls.get(wall).tint() : (sky.getRGB(x, y) & 0xffffff);
                assertEquals(expected, image.getRGB(x, y) & 0xffffff, x + "," + y);
            }
        }
    }

    @Test
    void invisibleAndDegenerateShapesDoNotHideTheBackdrop() throws Exception {
        var invisible = box(-3, 0xff0000, 0, CameraFrame.ALL_FACES);
        var noFaces = box(-3, 0xff0000, 1, 0);
        var degenerate = new CameraFrame.Cube(new Vector3d(0, 0, -3), new Quaterniond(),
                new Vector3d(1, 0, 1), -1, 0, false);
        assertArrayEquals(image(CameraFrame.Band.OPTICAL, 64, 64, List.of()),
                image(CameraFrame.Band.OPTICAL, 64, 64, List.of(invisible, noFaces, degenerate)));
    }
}
