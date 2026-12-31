package lvjia.nadir.universe;

import lvjia.nadir.satellite.StationKeeping;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static lvjia.nadir.universe.Celestial.*;
import static org.junit.jupiter.api.Assertions.*;

class PlanetaryDynamicsTest {
    @Test
    void positionsAndVelocitiesMatchIndependentHorizonsVectors() {
        // Horizons VECTORS (km and km/s), JD 2451545.0 TDB, J2000 ecliptic.
        // Planetary barycentres use 500@10. Moons use the parent body's centre.
        checkVector(MERCURY, -19461726.356, -66913275.264, -3679854.344, 36.994991857, -11.164415926, -4.307628119);
        checkVector(VENUS, -107456494.052, -4885014.976, 6135634.300, 1.381906029, -35.140295176, -0.560042338);
        checkVector(EARTH, -26502576.890, 144693955.628, -170.433, -29.786440788, -5.478176822, 0.000041973);
        checkVector(MARS, 208048140.642, -2007052.628, -5156288.959, 1.162672437, 26.296064540, 0.522297007);
        checkVector(CERES, -355942358.502, 119003017.590, 69264647.632, -6.205936548, -18.329113104, 0.578053132);
        checkVector(JUPITER, 598567583.598, 439604728.492, -15226860.653, -7.909837689, 11.156133097, 0.130862677);
        checkVector(SATURN, 958385124.220, 982856457.211, -55213047.492, -7.432021998, 6.735913713, 0.178249758);
        checkVector(URANUS, 2158975019.759, -2054625247.237, -35625489.420, 4.637024236, 4.627657581, -0.042891759);
        checkVector(NEPTUNE, 2515046428.529, -3738714513.276, 19032271.940, 4.465902050, 3.076627073, -0.166063359);
        checkVector(PLUTO, -1477331666.009, -4182576442.612, 875214251.752, 5.244151359, -2.662610373, -1.233148149);
        checkVector(HAUMEA, -6879969296.739, -766013246.866, 3348842169.166, 0.825820121, -3.571170549, 0.637194717);
        checkVector(MAKEMAKE, -6519247565.998, 1717135930.978, 3727712001.632, -1.227230256, -3.648441064, 0.292028022);
        checkVector(ERIS, 13223455736.447, 4602415201.774, -3903665222.378, -0.352485289, 1.689192695, 1.504535561);
        checkVector(MOON, -291608.384, -274979.742, 36271.197, 0.643531389, -0.730983983, -0.011506465);
        checkVector(PHOBOS, -1988.978, -9287.524, 558.161, 1.843182348, -0.444516155, -0.917193370);
        checkVector(DEIMOS, 10366.440, -19995.339, -6530.544, 1.040856467, 0.702770336, -0.499664910);
        checkVector(IO, 399714.236, 129266.651, 10663.256, -5.397081716, 16.534422084, 0.505434620);
        checkVector(EUROPA, -561244.474, -356013.059, -17954.098, 7.462294847, -11.688500692, -0.217288235);
        checkVector(GANYMEDE, -821345.095, -685388.824, -34557.737, 6.987637099, -8.337538669, -0.230346069);
        checkVector(CALLISTO, 325079.731, 1852260.034, 64754.766, -8.072972274, 1.480729115, -0.058435684);
        checkVector(ENCELADUS, 161710.097, -159324.813, 67786.573, 9.219209164, 7.328294367, -4.734462993);
        checkVector(TITAN, -946802.938, 766868.032, -302959.988, -3.561343519, -3.479026338, 2.145177885);
        checkVector(TITANIA, -63107.002, -46441.094, -428906.465, -3.525353166, 0.832944981, 0.419654340);
        checkVector(OBERON, -560569.960, 104036.897, -124464.167, -0.575249051, 0.556241838, 3.047650833);
        checkVector(TRITON, -205696.474, 124061.524, 261000.774, 2.990437882, 3.089433410, 0.888035407);
        checkVector(CHARON, -6837.721, -14480.600, -11298.556, -0.144326148, -0.056938805, 0.160286308);
        checkVector(BENNU, -72177983.289, 123666711.051, 13333804.814, -30.197847736, -12.108584294, -1.156026745);
        checkVector(EROS, -179070469.436, -83966478.432, -37333574.050, 6.224413102, -25.853325596, -1.812752416);
        checkVector(DIDYMOS, -192047397.830, 146399983.444, 13401035.331, -20.374051514, -11.881867595, 0.958190420);
        checkVector(VESTA, -202492751.287, -250297681.406, 32148853.391, 16.664933260, -12.817517766, -1.637447175);
        checkVector(ARROKOTH, -889121363.063, -6500548347.349, 273342578.327, 4.483181137, -0.435524737, -0.050654386);
        checkVector(MIMAS, 140987.947, -107642.935, 44398.636, 9.354375771, 9.641566603, -5.524773191);
        checkVector(TETHYS, 217033.761, -186441.086, 70590.998, 7.600784784, 7.176012472, -4.423593295);
        checkVector(DIONE, 228548.634, -273815.547, 121141.744, 7.931813887, 5.113314544, -3.449738204);
        checkVector(RHEA, -524762.378, -1484.483, 54641.080, 0.431778894, -7.506211686, 3.913181470);
        checkVector(IAPETUS, -2853773.239, -2019928.319, 1050756.913, 1.920777322, -2.529407391, 0.212951113);
        checkVector(MIRANDA, -104329.532, 4597.697, -77052.510, -3.876424818, 1.220711883, 5.306513645);
        checkVector(ARIEL, 175677.936, -46703.818, -59273.448, -1.827792284, -0.318283923, -5.178845560);
        checkVector(UMBRIEL, 100010.324, -55025.286, -240255.068, -4.217267273, 0.664377793, -1.886126339);
        checkVector(PROTEUS, 46051.794, -94011.165, -53714.701, 6.447950771, 3.871220188, -1.239265696);
        checkVector(NEREID, 893764.562, 9317777.488, 679586.769, -0.445796965, -0.128202022, -0.034234857);
    }

    private static void checkVector(Celestial type, double x, double y, double z, double vx, double vy, double vz) {
        double familyMass = type.coreMass;
        for (Celestial other : values()) if (other.primary == type) familyMass += other.coreMass;
        var host = type.primary == null ? SUN : type.primary;
        var state = type.orbit.around(host.coreMass, familyMass);
        // The catalogue rounds both angle inputs and published GM values.
        assertEquals(0, state.position().mul(1_000).distance(x, z, y), 0.1, type.id());
        assertEquals(0, state.velocity().mul(1_000.0 / 72).distance(vx, vz, vy), 1e-5, type.id());
    }

    @Test
    void allCatalogueOrbitsAreEllipsesWithConservedEnergyAndAngularMomentum() {
        int bodies = 0;
        for (Celestial type : values()) {
            if (type.orbit == null) continue;
            bodies++;
            var host = type.primary == null ? SUN : type.primary;
            var orbit = type.orbit;
            double e = orbit.eccentricity();
            assertTrue(e > 0 && e < 1, type.id());
            assertTrue(orbit.inclination() > 0, type.id());
            assertTrue(orbit.axis() * (1 - e) > (type.diameter() + host.diameter()) * 0.5, type.id());
            double mu = OrbitMath.SOLAR_G * (host.coreMass + type.coreMass);
            var state = orbit.around(host.coreMass, type.coreMass);
            double radius = state.position().length();
            double energy = state.velocity().lengthSquared() / 2 - mu / radius;
            double h2 = state.position().cross(state.velocity(), new Vector3d()).lengthSquared();
            assertEquals(1, -2 * energy * orbit.axis() / mu, 1e-12, type.id());
            assertEquals(1 - e * e, h2 / (mu * orbit.axis()), 1e-12, type.id());
            var near = atAnomaly(orbit, 0, mu);
            var far = atAnomaly(orbit, Math.PI, mu);
            assertEquals(1 - e, near.position().length() / orbit.axis(), 1e-12, type.id());
            assertEquals(1 + e, far.position().length() / orbit.axis(), 1e-12, type.id());
            assertTrue(near.velocity().length() > far.velocity().length(), type.id());
        }
        assertEquals(42, bodies);
        assertEquals(11.9215, DIMORPHOS.orbitalPeriodDays() * 24, 1e-5);
        assertEquals(0.75065, NEREID.eccentricity(), 1e-5);
        assertEquals(11.594, NEREID.rotationDays() * 24, 1e-5);
    }

    private static OrbitMath.State atAnomaly(OrbitMath.Elements orbit, double mean, double mu) {
        var elements = new OrbitMath.Elements(orbit.axis(), orbit.eccentricity(), orbit.inclination(),
                orbit.node(), orbit.argumentOfPeriapsis(), mean);
        return elements.initial(Math.sqrt(mu / orbit.axis()));
    }

    @Test
    void diameterMassGravityAndEscapeSpeedUseTheSameUnits() {
        assertEquals(149597.8707, AU, 1e-10);
        assertEquals(1e9, EARTH.coreMass);
        assertEquals(12.7420168, EARTH.side, 1e-9);
        assertEquals(1391.4, SUN.side, 1e-9);
        assertEquals(0.165, MOON.surfaceGravityRatio(), 0.001);
        assertEquals(11.186, EARTH.escapeSpeed(EARTH.coreMass, EARTH.side / 2) * 1000 / 72, 0.002);
        assertEquals(365.254, EARTH.orbitalPeriodDays(), 0.001);
        assertEquals(1471, EARTH.gravityRange(), 2);
        for (Celestial body : values()) {
            if (body.coreMass == 0) continue;
            double radius = body.diameter() / 2;
            double mu = OrbitMath.SOLAR_G * body.coreMass;
            assertEquals(1, mu * 1e9 / (72 * 72 * body.gmKm3s2()), 1e-12, body.id());
            assertTrue(body.gravityRange() > radius, body.id());
            double speed = body.escapeSpeed(body.coreMass, radius);
            assertEquals(1, speed * speed * radius / (2 * mu), 1e-12, body.id());
        }
    }

    @Test
    void naturalSatelliteLaunchUsesEarthRelativePerigeeVelocity() {
        double axis = StationKeeping.DEFAULT_AXIS;
        double e = StationKeeping.DEFAULT_ECCENTRICITY;
        var orbit = new OrbitMath.Elements(axis, e, StationKeeping.DEFAULT_INCLINATION, 0, 0, 0);
        var state = orbit.around(EARTH.coreMass, 12);
        assertEquals(42.164 * (1 - .012), state.position().x, 1e-10);
        assertEquals(0, state.velocity().x, 1e-12);
        assertEquals(9.2, Math.toDegrees(Math.atan2(state.velocity().y, state.velocity().z)), 1e-10);
        double speed = Math.sqrt(OrbitMath.SOLAR_G * (EARTH.coreMass + 12) * (1 + e) / (axis * (1 - e)));
        assertEquals(speed, state.velocity().length(), 1e-12);
    }

    @Test
    void poleDirectionsIncludeRetrogradeSpinAndUranianMoons() {
        assertEquals(23.439, EARTH.obliquityDegrees(), 0.001);
        assertEquals(177.4, VENUS.obliquityDegrees(), 0.1);
        assertEquals(97.8, URANUS.obliquityDegrees(), 0.1);
        assertEquals(119.5, PLUTO.obliquityDegrees(), 0.2);
        assertEquals(26.7, SATURN.obliquityDegrees(), 0.2);
        assertEquals(6.7, MOON.obliquityDegrees(), 0.2);
        assertTrue(TITANIA.inclinationDegrees() > 90);
        assertTrue(TRITON.inclinationDegrees() > 90);
        assertTrue(OBERON.obliquityDegrees() < 1);
        assertTrue(TRITON.obliquityDegrees() < 1);
    }

    @Test
    void dayTimeControlsSolarHourWhileTheFixedPolePreservesSeasons() {
        var light = new Vector3d(0, 0, 1);
        for (int tick : new int[]{0, 6000, 12000, 18000, 23999}) {
            double day = EarthRotation.solarPhase(tick);
            var orientation = EarthRotation.orientation(light, day);
            var local = orientation.transformInverse(new Vector3d(light));
            double cos = Math.cos(OrbitMath.OBLIQUITY);
            assertEquals(cos * Math.cos(Math.TAU * day), local.x, 1e-12);
            assertEquals(Math.sin(OrbitMath.OBLIQUITY), local.y, 1e-12);
            assertEquals(-cos * Math.sin(Math.TAU * day), local.z, 1e-12);
        }
        var noon = EarthRotation.orientation(light, 0);
        var winter = EarthRotation.orientation(new Vector3d(light).negate(), 0);
        assertEquals(0, winter.transform(new Vector3d(0, 1, 0)).distance(noon.transform(new Vector3d(0, 1, 0))), 1e-12);
        assertEquals(0, EarthRotation.spin(noon, noon).length(), 1e-12);
        var previous = EarthRotation.orientation(light, EarthRotation.solarPhase(23999));
        var current = EarthRotation.orientation(light, EarthRotation.solarPhase(24000));
        assertEquals(Math.TAU / 1200, EarthRotation.spin(previous, current).length(), 1e-12);
    }
}
