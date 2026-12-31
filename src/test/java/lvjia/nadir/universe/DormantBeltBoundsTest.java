package lvjia.nadir.universe;

import lvjia.nadir.satellite.Proximity;
import net.minecraft.nbt.CompoundTag;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DormantBeltBoundsTest {
    private static final double SOLAR_MASS = Celestial.SUN.coreMass;
    private static final double ROCK_RADIUS = 2.5;
    private static final double HORIZON = 4;
    private static final double MARGIN = 0.75;

    private static BeltData.Rock rock(long id, Vector3d position, Vector3d velocity) {
        return new BeltData.Rock(new UUID(1, id), Celestial.ASTEROID, position, velocity,
                new Quaterniond(), new Vector3d(), new Vector3d(), 1);
    }

    @Test
    void loadWakeSleepAndRebasedClockNeverReuseAnUnsafeEnvelope() {
        var belt = new BeltData();
        var center = new Vector3d(100, 20, -30);
        var query = new Vector3d(center);
        var still = new Vector3d();
        assertFalse(belt.mayApproach(query, still, 5, HORIZON)); // empty
        var distant = rock(1, new Vector3d(center).add(1000, 0, 0), still);
        belt.putDormant(distant);
        assertTrue(belt.mayApproach(query, still, 5, HORIZON)); // no bounds yet
        belt.advance(0, center, SOLAR_MASS);
        assertFalse(belt.mayApproach(query, still, 5, HORIZON));
        center.add(1000, 0, 0);
        assertFalse(belt.mayApproach(query, still, 5, HORIZON)); // origin was copied
        center.set(query);

        var loaded = BeltData.load(belt.save(new CompoundTag(), null), null);
        assertTrue(loaded.mayApproach(query, still, 5, HORIZON)); // derived bounds not persisted
        loaded.advance(0, center, SOLAR_MASS);
        assertFalse(loaded.mayApproach(query, still, 5, HORIZON));

        var close = rock(2, new Vector3d(query), still);
        loaded.putDormant(close);
        assertTrue(loaded.mayApproach(query, still, 5, HORIZON)); // new body invalidates
        var before = new Vector3d(close.position());
        loaded.advance(1000, center, SOLAR_MASS); // discontinuous tick: no physical catch-up
        assertEquals(before, close.position());
        assertTrue(loaded.mayApproach(query, still, 5, HORIZON));
        loaded.dormant.remove(close.id()); // wake removes: previous envelope still conservative
        assertTrue(loaded.mayApproach(query, still, 5, HORIZON));
        loaded.advance(900, center, SOLAR_MASS); // clock rewind rebuilds valid bounds
        assertFalse(loaded.mayApproach(query, still, 5, HORIZON));
        loaded.dormant.clear();
        assertFalse(loaded.mayApproach(query, still, 5, HORIZON));
    }

    @Test
    void touchingFourSecondSweepAndLargeCoordinatesAreNotPruned() {
        var belt = new BeltData();
        var center = new Vector3d(25_000_000, -5, 4_000_000);
        var moving = rock(1, new Vector3d(center).add(1000, 0, 0), new Vector3d(-3, 0, 0));
        belt.putDormant(moving);
        belt.advance(0, center, SOLAR_MASS);
        double safe = 5.0;
        var speed = new Vector3d(12, 0, 0);
        double reach = safe + HORIZON * (3 + 12);
        // The inward and outward sides of the shell must both preserve its boundary.
        for (double sign : new double[]{-1, 1}) {
            var boundary = new Vector3d(moving.position()).add(sign * reach, 0, 0);
            assertTrue(belt.mayApproach(boundary, speed, safe, HORIZON));
            assertTrue(belt.mayApproach(new Vector3d(boundary).add(sign * 1e-8, 0, 0), speed, safe, HORIZON));
            assertFalse(belt.mayApproach(new Vector3d(boundary).add(sign * 0.001, 0, 0), speed, safe, HORIZON));
        }
        var alreadyOverlapping = new Vector3d(moving.position());
        assertTrue(belt.mayApproach(alreadyOverlapping, speed, safe, HORIZON));
    }

    @Test
    void unknownAndOverflowingValuesFallBackToTheOriginalScan() {
        var belt = new BeltData();
        belt.putDormant(rock(1, new Vector3d(1000, 0, 0), new Vector3d()));
        var zero = new Vector3d();
        belt.advance(0, zero, SOLAR_MASS);
        assertFalse(belt.mayApproach(zero, zero, 5, HORIZON));
        assertTrue(belt.mayApproach(new Vector3d(Double.NaN, 0, 0), zero, 5, HORIZON));
        assertTrue(belt.mayApproach(zero, new Vector3d(1e200, 0, 0), 5, HORIZON));
        assertTrue(belt.mayApproach(zero, zero, Double.POSITIVE_INFINITY, HORIZON));
        assertTrue(belt.mayApproach(zero, zero, 5, Double.NaN));
        belt.advance(4, new Vector3d(Double.NaN, 0, 0), SOLAR_MASS);
        assertTrue(belt.mayApproach(zero, zero, 5, HORIZON));
        belt.advance(4, zero, SOLAR_MASS);
        assertFalse(belt.mayApproach(zero, zero, 5, HORIZON));
        belt.putDormant(rock(2, new Vector3d(1e200, 0, 0), zero));
        belt.advance(4, zero, SOLAR_MASS);
        assertTrue(belt.mayApproach(zero, zero, 5, HORIZON));
    }

    // The default generator's exact orbit seed and RNG order, without loading a server or block models.
    private static BeltData defaultBelts() {
        var belt = new BeltData();
        var random = new Random(2 ^ 408719L);
        int count = BeltData.MAIN_COUNT + BeltData.KUIPER_COUNT;
        for (int i = 0; i < count; i++) {
            boolean outer = i >= BeltData.MAIN_COUNT;
            double au = outer ? random.nextDouble(32, 49) : random.nextDouble(2.15, 3.25);
            var elements = OrbitMath.Elements.solar(au, random.nextDouble(0.03, 0.16),
                    random.nextDouble(1, 10), i * 137.50776405 % 360,
                    random.nextDouble(360), random.nextDouble(360));
            var state = elements.initial(OrbitMath.circularRelativeSpeed(elements.axis() * elements.axis(),
                    SOLAR_MASS, 0, OrbitMath.SOLAR_G));
            UUID id = new UUID(random.nextLong(), random.nextLong());
            Quaterniond rotation = new Quaterniond().rotateXYZ(random.nextDouble(Math.TAU),
                    random.nextDouble(Math.TAU), random.nextDouble(Math.TAU));
            Vector3d spin = rotation.transform(new Vector3d(0, Math.TAU / random.nextDouble(5, 36), 0));
            belt.putDormant(new BeltData.Rock(id, outer ? Celestial.KUIPER : Celestial.ASTEROID,
                    state.position(), state.velocity(), rotation, spin, new Vector3d(), 1));
        }
        belt.advance(0, new Vector3d(), SOLAR_MASS);
        return belt;
    }

    @Test
    void defaultBeltBroadPhaseMatchesRealProximityOnRandomAndBoundaryScans() {
        var belt = defaultBelts();
        assertEquals(2034, belt.dormant.size());
        var random = new Random(21);
        var before = new Proximity();
        var after = new Proximity();
        var rocks = belt.dormant.values().toArray(BeltData.Rock[]::new);
        int skipped = 0, hits = 0;
        for (int i = 0; i < 10_000; i++) {
            // Exercise advance-derived bounds as well as the initial non-integrating rebuild.
            if (i % 1000 == 0) belt.advance(i / 250L, new Vector3d(), SOLAR_MASS);
            double radius = random.nextDouble(0, 24_000), azimuth = random.nextDouble(Math.TAU);
            var position = new Vector3d(radius * Math.cos(azimuth), random.nextDouble(-80, 80), radius * Math.sin(azimuth));
            var velocity = new Vector3d(random.nextDouble(-90, 90), random.nextDouble(-10, 10), random.nextDouble(-90, 90));
            double hull = random.nextDouble(1.5, 100);
            if (i % 23 == 0) { // guaranteed nearby cases, including outer-belt craft
                var target = rocks[i % rocks.length];
                position.set(target.position()).add(1, 0, 0);
                velocity.set(target.velocity());
            } else if (i % 19 == 0) { // many ordinary Earth-orbit satellites
                position.set(375 * Math.cos(azimuth), 0, 375 * Math.sin(azimuth));
                velocity.normalize(12);
            }
            before.reset(position, velocity, hull);
            after.reset(position, velocity, hull);
            for (var r : rocks) before.check(r.id(), r.position(), r.velocity(), ROCK_RADIUS);
            if (belt.mayApproach(position, velocity, ROCK_RADIUS + hull + MARGIN, HORIZON)) {
                for (var r : rocks) after.check(r.id(), r.position(), r.velocity(), ROCK_RADIUS);
            } else skipped++;
            // Only an actual threat populates the escape vector. The full scan and the pruned
            // scan must select the exact same escape direction, not merely both finish normally.
            assertEquals(before.escape, after.escape, "Belt proximity differs at scan " + i);
            if (before.escape.lengthSquared() > 0) hits++;
        }
        assertTrue(skipped > 500, "Expected useful inner-system pruning");
        assertTrue(hits > 100, "Expected actual collision candidates in the tested scans");
    }
}
