package lvjia.nadir.world;

import lvjia.nadir.universe.Celestial;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static lvjia.nadir.universe.Celestial.*;
import static lvjia.nadir.world.Atmosphere.*;
import static org.junit.jupiter.api.Assertions.*;

class AtmosphereTest {
    @Test
    void giantDescentCrossesTheCloudsAndDeepEnvelopeBeforeColliding() {
        for (var body : new Celestial[]{JUPITER, SATURN, URANUS, NEPTUNE}) {
            var layers = java.util.EnumSet.noneOf(Layer.class);
            double pressure = 0;
            for (int depth = 0; depth <= body.width() / 2 - body.solidRadius(); depth++) {
                var air = terrain(body, -depth);
                assertTrue(air.pressureBar() > pressure, body.id());
                pressure = air.pressureBar();
                layers.add(air.layer());
            }
            assertTrue(layers.contains(Layer.SULFIDE_CLOUD));
            assertTrue(layers.contains(Layer.WATER_CLOUD));
            assertTrue(layers.contains(body == JUPITER || body == SATURN
                    ? Layer.METALLIC_HYDROGEN : Layer.HOT_ICE_MIXTURE));
            assertTrue(layers.contains(body == JUPITER ? Layer.DILUTE_CORE : Layer.CORE));
            var decks = CloudLayer.of(body);
            assertEquals(Layer.WATER_CLOUD, terrain(body, decks.get(0).blocks()).layer());
            assertEquals(Layer.SULFIDE_CLOUD, terrain(body, decks.get(1).blocks()).layer());
        }
    }

    @Test
    void cloudsFollowTheObserverAcrossTheShellAndHaveIndependentWind() {
        for (var body : Celestial.values()) {
            for (boolean terrain : new boolean[]{false, true}) {
                var outside = new Vector3d(900, 0, 900);
                var layers = CloudLayer.visible(body, terrain, outside, 1000);
                if (body == MOON || body == SUN || body == MERCURY) assertTrue(layers.isEmpty());
                if (layers.isEmpty()) continue;
                assertTrue(Atmosphere.hazeHeight(body, terrain) > 0);
                for (var layer : layers) {
                    assertEquals(3, layer.faces());
                    assertTrue(layer.radius() > 0 && layer.opacity() > 0);
                }
                if (giant(body)) {
                    assertEquals(1, layers.getFirst().opacity());
                    assertEquals((terrain ? body.width() : body.side) * .5, layers.getFirst().radius());
                }
            }
        }
        var winds = CloudLayer.visible(VENUS, true, new Vector3d(0, 90, 0), 250);
        assertNotEquals(winds.getFirst().phase(), winds.getLast().phase());
        var above = CloudLayer.visible(EARTH, true, new Vector3d(0, 90, 0), 250);
        assertEquals(1, above.size());
        assertNotNull(above.getFirst().earth());
        assertEquals(EarthClouds.TOP, above.getFirst().radius());
        assertEquals(1.0 / 256, CloudLayer.visible(EARTH, true, new Vector3d(0, 90, 0), 400)
                .getFirst().phase());
        assertEquals(16, above.getFirst().faces());
        var ground = CloudLayer.visible(EARTH, true, new Vector3d(0, 64, 0), 250);
        assertEquals(63, ground.getFirst().faces());
        assertEquals(above.getLast().radius(), ground.getFirst().radius());
    }

    @Test
    void earthCloudsMoveExactlyOneVanillaCellEveryFourHundredTicks() {
        var eye = new Vector3d(0, 0, 250);
        var first = CloudLayer.visible(EARTH, true, eye, 0).getFirst();
        var second = CloudLayer.visible(EARTH, true, eye, 400).getFirst();
        int clear = 0, cloudy = 0;
        for (int face = 0; face < 6; face++) {
            for (int i = 0; i < EarthClouds.CELLS - 1; i++) {
                double u = (i + .5) / EarthClouds.CELLS;
                int pixel = second.earth().sample(face, second.phase(), u, .5);
                assertEquals(first.earth().sample(face, first.phase(), u + 1.0 / EarthClouds.CELLS, .5), pixel);
                if ((pixel >>> 24) == 0) clear++;
                else cloudy++;
            }
        }
        assertTrue(clear > 0 && cloudy > 0);
    }

    @Test
    void allProfilesAreBoundedAndPressureDecreasesWithHeight() {
        for (var body : Celestial.values()) {
            if (body.side <= 0) continue;
            var last = sample(body, -64);
            for (double y = -63.5; y <= 512; y += .5) {
                var air = sample(body, y);
                assertTrue(air.pressureBar() >= 0 && air.pressureBar() <= last.pressureBar() + 1e-9, body.id());
                assertTrue(air.density() >= 0 && air.density() <= last.density() + 1e-9, body.id());
                assertTrue(air.drag() >= 0 && air.drag() <= 1);
                assertTrue(air.opacity() >= 0 && air.opacity() <= 1);
                last = air;
            }
        }
    }

    @Test
    void physicalScalesAndVisualBlendingAreIndependent() {
        assertEquals(1, sample(EARTH, 64).density());
        assertEquals(1.01325 / Math.E, atAltitude(EARTH, 8.5).pressureBar(), 1e-12);
        assertTrue(sample(EARTH, 128).opacity() > .8);
        assertEquals(0, sample(EARTH, 416).opacity());
        assertEquals(92, sample(VENUS, 64).pressureBar());
        assertEquals(.00636, sample(MARS, 64).pressureBar());
        assertTrue(sample(TITAN, 64).density() > 4);
        assertTrue(sample(PLUTO, 64).opacity() < .2);
        assertTrue(sample(MOON, 64).density() < 1e-12);
        assertEquals(0, sample(DEIMOS, 64).drag());
        for (var body : Celestial.values()) {
            if (body.side <= 0) continue;
            for (int y = 65; y <= 512; y++) {
                var air = sample(body, y);
                assertEquals(air, atAltitude(body, (y - 64) * KM_PER_BLOCK));
                assertTrue(Math.abs(air.opacity() - sample(body, y - 1).opacity()) < .06, body.id());
            }
        }
    }

    @Test
    void giantBlockStrataAgreeWithTheirContinuousProfiles() {
        for (var body : new Celestial[]{JUPITER, SATURN, URANUS, NEPTUNE}) {
            assertTrue(giant(body));
            assertEquals(1, sample(body, 64).pressureBar());
            for (int y = -64; y <= 64; y++) {
                assertEquals(layer(body, y), sample(body, y).layer());
                assertEquals(sample(body, y - 1e-7).pressureBar(), sample(body, y + 1e-7).pressureBar(),
                        sample(body, y).pressureBar() * 1e-6);
            }
            assertEquals(body == JUPITER ? Layer.DILUTE_CORE : Layer.CORE, sample(body, CORE_Y).layer());
            if (body == JUPITER || body == SATURN) {
                assertEquals(Layer.AMMONIA_CLOUD, sample(body, 64).layer());
                assertEquals(Layer.METALLIC_HYDROGEN, sample(body, -40).layer());
            } else {
                assertEquals(Layer.METHANE_CLOUD, sample(body, 64).layer());
                assertEquals(Layer.HOT_ICE_MIXTURE, sample(body, -40).layer());
            }
        }
    }
}
