package lvjia.nadir.fleet;

import lvjia.nadir.universe.Celestial;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class FleetLanesTest {
    private static final double PAD = FleetLanes.LAUNCH_RADIUS;

    @Test void newlyDiscoveredPatrolsClearRealTerrainAndCompanionAnnuli() {
        // The old Earth scout in this reproduced seed could never clear its real terrain launch envelope.
        var old = FleetRoute.plan(12619)[0];
        double earth = Math.sqrt(3) * 81.5;
        var safe = FleetLanes.clear(old, earth);
        assertTrue(safe.radius() > old.radius());
        assertTrue(FleetLanes.inner(safe, safe.radius()) > earth + PAD);

        for (int seed = 0; seed < 512; seed++) {
            for (var route : FleetRoute.plan(seed)) {
                var fitted = FleetLanes.clear(route, FleetLanes.bodyRadius(route.primary()));
                assertEquals(route, fitted.withRadius(route.radius()), "Only the patrol axis may change");
                assertPort(fitted, fitted.primary());
                if (fitted.second() != null) assertPort(fitted, fitted.second());
                // Check actual trajectory extrema, not just the analytic envelope.
                for (int sample = 0; sample < 36; sample++) {
                    double distance = fitted.offsetAt(Math.TAU * sample / 36).length();
                    assertTrue(distance >= FleetLanes.inner(fitted, fitted.radius()) - 1e-8);
                    assertTrue(distance <= FleetLanes.outer(fitted, fitted.radius()) + 1e-8);
                }
            }
        }
    }

    private static void assertPort(FleetRoute route, Celestial port) {
        double inner = FleetLanes.inner(route, route.radius()), outer = FleetLanes.outer(route, route.radius());
        assertTrue(inner > FleetLanes.bodyRadius(port) + PAD, port + " terrain");
        for (var shell : FleetLanes.companions(port))
            assertTrue(inner > shell.outer() + PAD || outer < shell.inner() - PAD, port + " moon/ring");
    }

    @Test void savedShipKeepsItsSeededRadiusAndUuidAndUndiscoveredShipAdapts() {
        long seed = 12619;
        var original = FleetRoute.plan(seed);
        var id = UUID.fromString("416bb082-6deb-4430-9964-d55e4c7af393");
        var old = record(1, id, null);
        var fleet = Fleet.load(seed, true, old);
        assertEquals(original[0], fleet.planned(1, 200));
        assertTrue(fleet.planned(2, 200).radius() > original[1].radius());
        var saved = fleet.save(new CompoundTag(), null).getList("ships", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(id, saved.getUUID("id"));
        assertEquals(original[0].radius(), saved.getDouble("radius"));
        assertEquals(23, saved.getDouble("x"));
        var newRadius = FleetLanes.clear(original[0], 200).radius();
        var restarted = Fleet.load(seed, true, record(1, id, newRadius));
        assertEquals(original[0].withRadius(newRadius), restarted.planned(1, 300));
        assertEquals(original[1], Fleet.load(seed, false, new CompoundTag()).planned(2, 200));
    }

    @Test void partiallyDiscoveredFormationNeverSplitsAcrossLanesOrRates() {
        long seed = 0;
        while (FleetRoute.plan(seed)[FleetRoute.plan(seed).length - 1].formation() == 0) seed++;
        var routes = FleetRoute.plan(seed);
        int first = routes[routes.length - 1].formation();
        var newFleet = Fleet.load(seed, true, new CompoundTag());
        double newRadius = newFleet.planned(first, 142).radius();
        assertTrue(newRadius > routes[first - 1].radius());
        var oldFleet = Fleet.load(seed, true, record(first + 1, UUID.randomUUID(), null));
        var resumed = Fleet.load(seed, true, record(first + 1, UUID.randomUUID(), newRadius));
        for (int i = first; i <= routes.length; i++) {
            assertEquals(newRadius, newFleet.planned(i, 142).radius());
            assertEquals(routes[i - 1], oldFleet.planned(i, 142));
            assertEquals(newRadius, resumed.planned(i, 300).radius());
        }
    }

    private static CompoundTag record(int number, UUID id, Double radius) {
        var ship = new CompoundTag();
        ship.putInt("number", number);
        ship.putUUID("id", id);
        ship.putDouble("x", 23);
        ship.putDouble("y", 51);
        ship.putDouble("z", -79);
        if (radius != null) ship.putDouble("radius", radius);
        var ships = new ListTag();
        ships.add(ship);
        var save = new CompoundTag();
        save.put("ships", ships);
        return save;
    }
}
