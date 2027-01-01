package lvjia.nadir.world.weather;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.EarthTerrain;
import net.minecraft.core.Direction;
import net.minecraft.world.level.biome.Biome;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static lvjia.nadir.world.weather.PlanetWeather.Precipitation.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanetWeatherTest {
    @Test void clockSelectsOnlySupportedPhenomena() {
        for (var type : Celestial.values()) {
            var dry = PlanetWeather.climate(type, Biome.Precipitation.RAIN, 0, 0);
            var wet = PlanetWeather.climate(type, Biome.Precipitation.SNOW, .75f, .5f);
            switch (type) {
                case EARTH -> {
                    assertEquals(SNOW, wet.precipitation());
                    assertEquals(.75f, wet.intensity());
                    assertEquals(.5f, wet.thunder());
                    assertEquals(RAIN, PlanetWeather.climate(type, Biome.Precipitation.RAIN, .75f, 0).precipitation());
                    assertEquals(dry, PlanetWeather.climate(type, Biome.Precipitation.NONE, 1, 1));
                }
                case TITAN -> {
                    assertEquals(METHANE, wet.precipitation());
                    assertEquals(0, wet.thunder());
                }
                case VENUS -> { assertTrue(dry.permanentClouds()); assertEquals(dry, wet); }
                case JUPITER, SATURN, URANUS, NEPTUNE -> {
                    assertTrue(dry.permanentClouds()); assertTrue(wet.permanentClouds());
                    assertEquals(NONE, wet.precipitation()); assertEquals(0, wet.intensity()); assertEquals(.5f, wet.thunder());
                    assertEquals(dry, PlanetWeather.climate(type, Biome.Precipitation.RAIN, 1, 0));
                }
                default -> { assertFalse(dry.permanentClouds()); assertEquals(dry, wet); }
            }
        }
    }

    @Test void roofAndUpperBoundaryUseAnOutwardDistanceNotPlotY() {
        var wet = PlanetWeather.climate(Celestial.EARTH, Biome.Precipitation.RAIN, 1, .5f);
        for (var dir : Direction.values()) {
            var column = new PlanetWeather.Column(wet, dir, 64, 82);
            assertEquals(wet, column.atRadius(72)); assertEquals(wet, column.atRadius(64));
            assertEquals(NONE, column.atRadius(63.9).precipitation());
            assertEquals(0, column.atRadius(82.1).thunder());
            var point = new Vector3d(dir.getStepX(), dir.getStepY(), dir.getStepZ()).mul(72);
            assertEquals(dir, WeatherColumns.normal(point));
            assertEquals(0, WeatherColumns.ridge(point, dir));
        }
        assertEquals(Direction.DOWN, WeatherColumns.normal(new Vector3d(25, -25, 25)));
        assertEquals(25, WeatherColumns.ridge(new Vector3d(25, -25, 25), Direction.DOWN));
    }

    @Test void allSixTemperatureLookupsUseAltitudeAboveTheSameSeaDatum() {
        int radius = Celestial.EARTH.width() / 2;
        for (var face : Direction.values()) for (int offset : new int[]{-6, 0, 12, 20}) {
            int height = radius + offset;
            var point = EarthTerrain.climatePosition(face, height * face.getStepX(), height * face.getStepY(),
                    height * face.getStepZ());
            assertEquals(63 + offset, point.getY(), face.toString());
        }
    }

    @Test void flashesAreLocalBoundedAndRepeatAtAFrozenTick() {
        assertEquals(0, PlanetWeather.flash(Celestial.VENUS, 3));
        var previous = new Vector3d();
        int lit = 0;
        for (long tick = -400; tick < 800; tick++) {
            for (var face : Direction.values()) {
                var flash = PlanetWeather.flash(Celestial.NEPTUNE, face, tick);
                assertTrue(flash >= 0 && flash <= 1);
                var center = PlanetWeather.flashCenter(Celestial.NEPTUNE, face, tick);
                assertEquals(face, WeatherColumns.normal(center));
                assertEquals(1, Math.abs(center.get(face.getAxis().ordinal())));
                assertEquals(center, PlanetWeather.flashCenter(Celestial.NEPTUNE, face, tick));
                if (flash == 0 || face != Direction.DOWN) continue;
                if (PlanetWeather.flash(Celestial.NEPTUNE, face, tick-1) != 0) assertEquals(previous, center);
                previous.set(center); lit++;
            }
        }
        assertTrue(lit >= 36 && lit <= 48);
    }
}
