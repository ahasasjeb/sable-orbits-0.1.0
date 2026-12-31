package lvjia.nadir.client;

import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.Celestial;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyProjectionTest {
    private final Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9, 0.05f, 128);
    private final Vec3 eye = new Vec3(6_000_000, -1_000_000, 2_000_000);
    private final SkyProjection sky = new SkyProjection(new Matrix4f(), projection, eye, new Quaternionf(), 1080, 128);

    @Test
    void everyTerrainBodySelectsAnExistingAtlasRow() {
        for (Celestial type : Celestial.values()) {
            if (type.side <= 0) continue;
            assertTrue(type.textureIndex() >= 0 && type.textureIndex() < Celestial.ATLAS_ROWS, type.id());
        }
    }

    @Test
    void retainsSolarAndLunarAngularDiametersAndEclipseDepthAtMinimumViewDistance() {
        double moon = image(Celestial.MOON, 384.4);
        double sun = image(Celestial.SUN, Celestial.AU);
        assertTrue(moon < sun && sun < 1);
    }

    private double image(Celestial type, double distance) {
        var center = new Vector3d(eye.x, eye.y, eye.z - distance);
        var entry = new Entry(UUID.randomUUID(), type, center, new Quaternionf(), 0, type.side);
        Matrix4f transform = sky.relative(entry, sky.distance(entry), SkyProjection.extent(entry, distance));
        Vector3f edge = transform.transformPosition(new Vector3f((float) (type.side / 2), 0, 0));
        assertEquals(0.52, 2 * Math.toDegrees(Math.atan2(edge.x, -edge.z)), 0.02);
        return projection.transformProject(edge).z;
    }

    @Test
    void terrainSunIsResolvedFromEarthAndMatchesTheBlocksDuringApproach() {
        var type = Celestial.SUN;
        var center = new Vector3d(eye.x, eye.y, eye.z - Celestial.AU);
        var sun = new Entry(UUID.randomUUID(), type, center, new Quaternionf(), 0, type.width());
        assertEquals(type.side, SkyProjection.width(sun, Celestial.AU), 1e-8);
        assertTrue(!sky.unresolved(sun, Celestial.AU));
        assertEquals(type.width(), SkyProjection.width(sun, 245));
    }

    @Test
    void retainsBackCornersAndRingEdgesInsideTheFarPlane() {
        for (double radius : new double[]{SaturnRings.OUTER, Celestial.SUN.side * Math.sqrt(3) / 2}) {
            for (double distance : new double[]{radius * 0.7, radius + 5, radius * 8, 18_000_000}) {
                assertTrue((distance + radius) * sky.scale(distance, radius) < sky.far);
            }
        }
    }

    @Test
    void unresolvedPlanetBrightnessDependsOnPhaseAndDistances() {
        double au = Celestial.AU;
        double opposition = SkyProjection.magnitude(Celestial.EARTH, au, au, 1);
        assertEquals(-3.86, opposition, 0.15);
        assertTrue(SkyProjection.magnitude(Celestial.EARTH, au, au, 0) > opposition + 1);
        assertEquals(opposition + 5, SkyProjection.magnitude(Celestial.EARTH, au * 10, au, 1), 1e-9);
    }
}
