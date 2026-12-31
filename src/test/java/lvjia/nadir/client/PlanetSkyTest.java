package lvjia.nadir.client;

import net.minecraft.core.Direction;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlanetSkyTest {
    @Test
    void realSunElevationDrivesVanillaDaylightIncludingTiltedFaces() {
        assertEquals(0.75f, PlanetSky.timeOfDay(new Vector3d(1, 0, 0)));
        assertEquals(0, PlanetSky.timeOfDay(new Vector3d(0, 1, 0)));
        assertEquals(0.25f, PlanetSky.timeOfDay(new Vector3d(-1, 0, 0)));
        assertEquals(0.5f, PlanetSky.timeOfDay(new Vector3d(0, -1, 0)));
        for (Direction face : Direction.values()) {
            var point = new Vector3d(face.getStepX(), face.getStepY(), face.getStepZ());
            var local = new org.joml.Quaterniond().rotationTo(point, new Vector3d(0, 1, 0))
                    .transform(new Vector3d(2, 3, -7).normalize());
            double time = PlanetSky.timeOfDay(local);
            assertEquals(local.y, Math.cos(time * Math.TAU), 1e-6);
        }
    }
}
