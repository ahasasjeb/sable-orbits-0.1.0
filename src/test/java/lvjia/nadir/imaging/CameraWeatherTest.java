package lvjia.nadir.imaging;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.CloudLayer;
import lvjia.nadir.world.weather.PlanetWeather;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class CameraWeatherTest {
    private static final Vector3d CENTER = new Vector3d(0, 0, -200);
    private static final Quaterniond ROT = new Quaterniond();
    private static final int W = 256, H = 192;

    private static List<CameraFrame.Cube> jupiter(long tick, float thunder) {
        var clouds = CloudLayer.visible(Celestial.JUPITER, true, new Vector3d(CENTER).negate(), tick, thunder);
        var result = new ArrayList<CameraFrame.Cube>();
        for (var layer : clouds) {
            result.add(new CameraFrame.Cube(CENTER, ROT, new Vector3d(layer.radius()), layer));
        }
        return result;
    }

    private static int[] rgb(CameraFrame frame, List<CameraFrame.Cube> cubes) throws Exception {
        var image = ImageIO.read(new ByteArrayInputStream(frame.render(cubes).png()));
        return image.getRGB(0, 0, W, H, null, 0, W);
    }

    @Test void onlyTheActivePatchOnTheVisibleDeckFlashesInTheFrozenOpticalImage() throws Exception {
        long tick = 0;
        while (tick < 500 && PlanetWeather.flash(Celestial.JUPITER, Direction.SOUTH, tick) != 1) tick++;
        assertTrue(tick < 500);
        var clear = jupiter(tick, 0);
        var flash = jupiter(tick, 1);
        var center = PlanetWeather.flashCenter(Celestial.JUPITER, Direction.SOUTH, tick);
        for (var band : CameraFrame.Band.values()) {
            // View the unlit near face, so the transient does not depend on the Sun being visible.
            var frame = new CameraFrame(band, W, H, 60, new Vector3d(), ROT, new Vector3d(0, 0, -500));
            var a = rgb(frame, clear);
            var b = rgb(frame, flash);
            if (band != CameraFrame.Band.OPTICAL) {
                assertArrayEquals(a, b, band.name());
                continue;
            }
            double half = Celestial.JUPITER.width() * .5;
            double focal = W / (2 * Math.tan(Math.PI / 6));
            double blockPerPixel = (-CENTER.z - half) / focal;
            int different = 0;
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
                if (a[y * W + x] == b[y * W + x]) continue;
                double px = (x + .5 - W * .5) * blockPerPixel / half;
                double py = (H * .5 - y - .5) * blockPerPixel / half;
                assertTrue(Math.hypot(px - center.x, py - center.y) <= PlanetWeather.FLASH_RADIUS + 1e-6);
                different++;
            }
            assertTrue(different > 16 && different < W * H / 8, "changed pixels: " + different);
            // A newer, quiet observation cannot alter an already accepted exposure.
            jupiter(tick + 19, 0);
            assertArrayEquals(b, rgb(frame, flash));
            var front = new CameraFrame.Cube(new Vector3d(0, 0, -8), ROT, new Vector3d(6, 6, 1), -1, 0x50ab7f, false);
            var coveredClear = new ArrayList<>(clear);
            var coveredFlash = new ArrayList<>(flash);
            coveredClear.add(front);
            coveredFlash.add(front);
            assertArrayEquals(rgb(frame, coveredClear), rgb(frame, coveredFlash));
        }
    }

    @Test void closedAtmosphericBoundaryStopsStarsAndTelescopeButNotForegroundHull() throws Exception {
        var axis = new Vector3d(0, 0, -25);
        var telescope = Telescope.aim("test", new Vector3d(), ROT, axis, 2);
        var frame = new CameraFrame(CameraFrame.Band.OPTICAL, W, H, 60, new Vector3d(), ROT,
                new Vector3d(0, 0, -100), CameraFrame.Background.SPACE, Map.of(), telescope);
        var target = new CameraFrame.Cube(axis, ROT, new Vector3d(1), -1, 0xffdd30, true);
        var sky = new CameraFrame.Cube(new Vector3d(), ROT, new Vector3d(10),
                CameraFrame.ALL_FACES, new CameraFrame.FlatOverlay(0xff806650));
        assertTrue(frame.render(List.of(target)).targetPixels() > 0);
        var closed = frame.render(List.of(target, sky));
        assertEquals(0, closed.targetPixels());
        assertArrayEquals(frame.render(List.of(sky)).png(), closed.png());
        var hull = new CameraFrame.Cube(new Vector3d(0, 0, -4), ROT, new Vector3d(1), -1, 0x01981d, true);
        assertEquals(0xff01981d, rgb(frame, List.of(sky, target, hull))[H / 2 * W + W / 2]);
    }

    @Test void directSkyReturnsOnlyAboveThePermanentDeck() {
        for (var giant : List.of(Celestial.JUPITER, Celestial.SATURN, Celestial.NEPTUNE, Celestial.URANUS)) {
            assertEquals(0, CloudLayer.directSky(giant, true, -.2));
            assertEquals(.5, CloudLayer.directSky(giant, true, .5));
            assertEquals(1, CloudLayer.directSky(giant, true, 2));
        }
        assertEquals(0, CloudLayer.directSky(Celestial.VENUS, true, 2));
        assertEquals(1, CloudLayer.directSky(Celestial.VENUS, true, 3));
        for (var other : List.of(Celestial.EARTH, Celestial.TITAN, Celestial.MARS, Celestial.MOON))
            assertEquals(1, CloudLayer.directSky(other, true, 0));
    }
}
