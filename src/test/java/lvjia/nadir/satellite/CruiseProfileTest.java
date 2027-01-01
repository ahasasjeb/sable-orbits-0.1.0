package lvjia.nadir.satellite;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CruiseProfileTest {
    @Test
    void localFlightsKeepTheirEconomyProfileAndClosingSpeed() {
        double full = PowerBus.CAPACITY;
        assertEquals(3, CruiseProfile.automatic(12, 50, -8, full));
        assertEquals(Math.sqrt(62.5), CruiseProfile.automatic(12, 600, 0, full), 1e-12);
        assertEquals(Math.sqrt(62.5) / 2, CruiseProfile.automatic(48, 600, 0, full), 1e-12);
        assertEquals(10, CruiseProfile.automatic(12, 600, 10, full));
        assertEquals(12, CruiseProfile.automatic(12, 1440, 0, full));
        assertEquals(12, CruiseProfile.automatic(12, 8192, 0, full));
        assertEquals(12 + 1.0 / 3600, CruiseProfile.automatic(12, 8193, 0, full), 1e-12);
    }

    @Test
    void automaticDeepCruiseBudgetsForTwoBurnsAndRespectsTheCommandLimit() {
        double distance = 4_647_210;
        assertEquals(1300.6161111111112, CruiseProfile.automatic(13, distance, 0, 120_000), 1e-8);
        assertEquals(1500, CruiseProfile.automatic(13, distance, 1500, 120_000));
        assertEquals(2048, CruiseProfile.automatic(13, 10_000_000, 5000, 120_000));
        assertEquals(12, CruiseProfile.automatic(13, distance, 0, 2));
        assertEquals(20, CruiseProfile.automatic(400, distance, 0, 12_000));
        double full = CruiseProfile.automatic(100, distance, 0, 120_000);
        assertEquals(800, full);
        assertEquals(full / 2, CruiseProfile.automatic(100, distance, 0, 60_000));
    }

    @Test
    void fasterOrdersDoNotBypassFiniteAccelerationOrTheMovingTargetArrivalProfile() {
        var computer = new Guidance();
        var fast = computer.update("rendezvous", true, "level", 1000, 5, true, 2e6, 2048, 16);
        assertEquals(2048, fast.speed());
        var arrival = computer.update("rendezvous", true, "level", 100, 5, true, 120, 2048, 16);
        assertEquals(Math.sqrt(120 * 16 * .6), arrival.speed(), 1e-9);
        var target = computer.update("rendezvous", true, "level", 2, 5, true, 0, 2048, 16);
        assertEquals(0, target.speed());
        assertEquals(16, StationKeeping.limit(new org.joml.Vector3d(9999, 0, 0), 13).length() / 13);
    }
}
