package lvjia.nadir.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TelescopeTest {
    @Test void resolvesDistantPlanetFromTheRealEyeWithBoundedFineSteering() throws Exception {
        var eye = new Vector3d(-27400, 372, 144300);
        var attitude = new Quaterniond().rotationYXZ(.66, .02, .7);
        var direction = attitude.transform(new Vector3d(.01, -.002, -1)).normalize();
        var center = new Vector3d(eye).fma(4_640_000, direction);
        var scope = Telescope.aim("neptune", eye, attitude, center, 127);
        assertEquals(.003196, scope.fov(), .000002);
        assertTrue(scope.orientation().transform(new Vector3d(0, 0, -1)).distance(direction) < 1e-10);
        assertThrows(IllegalArgumentException.class, () -> Telescope.aim("neptune", eye, new Quaterniond(), center, 127));
        var planet = new CameraFrame.Cube(center, new Quaterniond().rotateYXZ(.3, .4, .1),
                new Vector3d(63.5), -1, 0x4284cc, false);
        var frame = new CameraFrame(CameraFrame.Band.OPTICAL, 256, 256, scope.fov(), eye,
                scope.orientation(), new Vector3d(), CameraFrame.Background.SPACE, Map.of(), scope);
        assertTrue(frame.centered(center));
        var photo = frame.render(List.of(planet));
        assertTrue(photo.targetPixels() > 15000 && photo.targetPixels() < 40000);

        var shield = new CameraFrame.Cube(new Vector3d(eye).fma(2, direction),
                new Quaterniond(), new Vector3d(.2), -1, 0xf0f0f0, true);
        assertEquals(0, frame.render(List.of(planet, shield)).targetPixels());
    }
}
