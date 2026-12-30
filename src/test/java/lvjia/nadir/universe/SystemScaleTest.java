package lvjia.nadir.universe;

import lvjia.nadir.satellite.StationKeeping;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static lvjia.nadir.universe.Celestial.*;
import static lvjia.nadir.universe.SystemScale.EXPANDED;
import static lvjia.nadir.universe.SystemScale.LEGACY;
import static org.junit.jupiter.api.Assertions.*;

class SystemScaleTest {
    private static final double CORNER = Math.sqrt(3) / 2;
    private static final Celestial[] PLANETS = {MERCURY, VENUS, EARTH, MARS, JUPITER, SATURN, URANUS, NEPTUNE};

    @Test void oneAuRulerOutToErisWithoutClippingItsEllipse() {
        double[] au = {.38710, .72334, 1, 1.52371, 5.20289, 9.53668, 19.18916, 30.06992};
        for (int i = 0; i < PLANETS.length; i++) {
            var body = PLANETS[i];
            assertEquals(au[i] * 512, body.orbit.axis(), 1e-9);
            assertEquals(au[i] * 375, body.legacyAxis, 1e-9);
        }
        assertEquals(.20564, MERCURY.orbit.eccentricity(), 1e-8);
        assertTrue(peri(MERCURY) > CORNER * (SUN.side + MERCURY.side) + 60);
        assertEquals(49_742.9504, EXPANDED.apoapsis(ERIS), 1e-5);
        for (Celestial body : values()) if (body.orbit != null && body.primary == null) {
            assertTrue(EXPANDED.apoapsis(body) < 50_000, body.id());
        }
        // Worst seeded belt or water-world ellipse, not just the starting phase.
        assertTrue(49 * EXPANDED.au() * 1.16 < EXPANDED.apoapsis(ERIS));
        assertTrue(48 * EXPANDED.au() * 1.08 < EXPANDED.apoapsis(ERIS));
    }

    @Test void solidSizesAndShellMassesUseTheWorldGeneration() {
        assertEquals(20, LEGACY.side(EARTH)); assertEquals(27, EXPANDED.side(EARTH));
        assertEquals(60, LEGACY.side(SUN)); assertEquals(82, EXPANDED.side(SUN));
        double growth = 512./375;
        for (Celestial body : values()) if (body.side > 0) {
            assertTrue(EXPANDED.side(body) > LEGACY.side(body), body.id());
            double oldMass = count(LEGACY.side(body)) * body.surfaceMassScale(LEGACY);
            double newMass = count(EXPANDED.side(body)) * body.surfaceMassScale(EXPANDED);
            assertEquals(growth*growth*growth, newMass / oldMass, 1e-12, body.id());
        }
        // Keep all three-block frames at their real block size; mining a rock never rescales its blocks.
        assertEquals(0, EXPANDED.side(SATELLITE));
        assertEquals(0, EXPANDED.side(BENNU));
        assertEquals(LEGACY.apoapsis(DIMORPHOS), EXPANDED.apoapsis(DIMORPHOS), 1e-12);
        assertEquals(1, SATELLITE.surfaceMassScale(EXPANDED));
    }

    @Test void neighboringMoonEnvelopesAndTheLowLunarOrbitDoNotIntersect() {
        for (Celestial moon : values()) if (moon.primary != null && moon.side > 0) {
            double hostClearance = peri(moon) - CORNER * (moon.side + moon.primary.side);
            assertTrue(hostClearance >= (moon == MOON ? 12 : 2) - 1e-9, moon.id());
            for (Celestial outer : values()) if (outer.primary == moon.primary && outer.side > 0
                    && outer.orbit.axis() > moon.orbit.axis()) {
                double gap = peri(outer) - EXPANDED.apoapsis(moon) - CORNER*(outer.side + moon.side);
                assertTrue(gap > 2, moon.id() + "/" + outer.id());
            }
            // Both layers can rotate: keep conservative envelopes inside the 384-high world.
            double hostY = EXPANDED.apoapsis(moon.primary) * Math.abs(Math.sin(moon.primary.orbit.tilt()));
            double moonY = EXPANDED.apoapsis(moon) * Math.abs(Math.sin(moon.orbit.tilt()));
            assertTrue(hostY + moonY + CORNER * moon.side < 188, moon.id());
        }
        assertEquals(23457.0/9375.0, DEIMOS.orbit.axis()/PHOBOS.orbit.axis(), 1e-10);
        assertTrue(EXPANDED.apoapsis(MOON) > 47 && EXPANDED.apoapsis(MOON) < 48);
    }

    @Test void referenceClocksAndGalileanResonanceSurviveExpansion() {
        for (Celestial body : new Celestial[]{EARTH, MERCURY, NEPTUNE, MOON, PHOBOS, IO}) {
            double ratio = period(body, EXPANDED) / period(body, LEGACY);
            // Fixed one-block softening produces a small correction on the very shortest orbits.
            assertEquals(1, ratio, .004, body.id());
        }
        assertEquals(2, period(EUROPA, EXPANDED)/period(IO, EXPANDED), 1e-4);
        assertEquals(4, period(GANYMEDE, EXPANDED)/period(IO, EXPANDED), .002);
    }

    @Test void oldAndNewBeltSnapshotsChooseTheirOwnUnitsWithoutRegeneration() {
        var old = new CompoundTag();
        old.putLong("tick", 32000);
        var legacy = BeltData.load(old, null);
        assertEquals(LEGACY, legacy.scale);
        // Merely loading/re-saving an unversioned world is not permission to upgrade it.
        var saved = legacy.save(new CompoundTag(), null);
        assertEquals(375, saved.getInt("blocks_per_au"));
        assertEquals(32000, saved.getLong("tick"));
        assertEquals(LEGACY, BeltData.load(saved, null).scale);
        var fresh = new BeltData();
        fresh.startNewSystem();
        var expanded = fresh.save(new CompoundTag(), null);
        assertEquals(512, expanded.getInt("blocks_per_au"));
        assertEquals(EXPANDED, BeltData.load(expanded, null).scale);
    }

    @Test void solarTidesLeaveAUsableMoonOrbitAcrossFourRevolutions() {
        // Three-body integration, not just a two-body Kepler radius check: same initial elements,
        // softened force and reciprocal local field as the real generator/stepper.
        var types = new Celestial[]{SUN, EARTH, MOON};
        var mass = new double[]{mass(SUN,EXPANDED),mass(EARTH,EXPANDED),mass(MOON,EXPANDED)};
        double earthMoon = mass[1] + mass[2];
        var earth = EARTH.orbit.initial(speed(EARTH, SUN, mass[0]+earthMoon));
        var moon = MOON.orbit.initial(speed(MOON, EARTH, earthMoon));
        var p = new Vector3d[]{new Vector3d(), new Vector3d(earth.position()).fma(-mass[2]/earthMoon, moon.position()),
                new Vector3d(earth.position()).fma(mass[1]/earthMoon, moon.position())};
        var v = new Vector3d[]{new Vector3d(), new Vector3d(earth.velocity()).fma(-mass[2]/earthMoon, moon.velocity()),
                new Vector3d(earth.velocity()).fma(mass[1]/earthMoon, moon.velocity())};
        final double dt = .5;
        double min = Double.POSITIVE_INFINITY, max = 0, swept = 0;
        var last = new Vector3d(moon.position()).normalize();
        var ray = new Vector3d();
        for (int step = 0; step < Math.ceil(4*period(MOON, EXPANDED)/dt); step++) {
            kick(types, p, v, mass, dt*.5);
            for (int i = 0; i < 3; i++) p[i].fma(dt, v[i]);
            kick(types, p, v, mass, dt*.5);
            p[2].sub(p[1], ray);
            double r = ray.length();
            min = Math.min(min,r); max = Math.max(max,r);
            ray.div(r); swept += last.angle(ray); last.set(ray);
        }
        assertTrue(min > CORNER*(EARTH.side+MOON.side)+8, "lunar low-orbit clearance, min="+min);
        assertTrue(max < 50, "moon escaped its expected orbit: "+max);
        double parkingClearance = StationKeeping.earthParkingRadius(EXPANDED) - max - CORNER*MOON.side;
        assertTrue(parkingClearance >= 4, "parking orbit inside the perturbed lunar envelope: "+parkingClearance);
        assertTrue(swept/Math.TAU > 3.8 && swept/Math.TAU < 4.2, "turns="+swept/Math.TAU);
    }

    private static void kick(Celestial[] types, Vector3d[] p, Vector3d[] v, double[] m, double dt) {
        var d = new Vector3d();
        for (int i=0;i<3;i++) for (int j=i+1;j<3;j++) {
            p[j].sub(p[i],d);
            double r2=d.lengthSquared();
            double g=OrbitMath.pairGravity(types[i],types[j])+types[i].localGravity(r2,EXPANDED)+types[j].localGravity(r2,EXPANDED);
            double impulse=OrbitMath.impulseFactor(r2,m[i],m[j],dt,g);
            v[i].fma(impulse/m[i],d); v[j].fma(-impulse/m[j],d);
        }
    }

    private static double speed(Celestial body, Celestial host, double m) {
        double r2 = body.orbit.axis()*body.orbit.axis();
        return OrbitMath.circularRelativeSpeed(r2,m,0,OrbitMath.pairGravity(body,host)+host.localGravity(r2,EXPANDED));
    }
    private static double peri(Celestial body) { return body.orbit.axis() * (1 - body.orbit.eccentricity()); }
    private static double count(int side) {
        int hollow = Math.max(0, side >= 18 ? side-2 : 0);
        return side*side*side - hollow*hollow*hollow;
    }
    private static double mass(Celestial body, SystemScale scale) {
        double material = switch (body) {
            case SUN -> 56;
            case JUPITER,SATURN,URANUS,NEPTUNE -> 1.25;
            case MOON,PHOBOS,IO,EUROPA,GANYMEDE -> .01;
            default -> .1;
        };
        return count(scale.side(body)) * body.surfaceMassScale(scale) * material;
    }
    private static double period(Celestial body, SystemScale scale) {
        var host = body.primary == null ? SUN : body.primary;
        double a = scale == LEGACY ? body.legacyAxis : body.orbit.axis();
        double g = OrbitMath.pairGravity(host,body) + host.localGravity(a*a,scale);
        return Math.TAU*a / OrbitMath.circularRelativeSpeed(a*a, mass(host,scale), mass(body,scale), g);
    }
}
