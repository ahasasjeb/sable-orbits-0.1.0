package lvjia.nadir.world;

import lvjia.nadir.universe.Celestial;
import org.junit.jupiter.api.Test;

import static lvjia.nadir.universe.Celestial.*;
import static lvjia.nadir.world.Atmosphere.*;
import static org.junit.jupiter.api.Assertions.*;

class AtmosphereTest {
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
