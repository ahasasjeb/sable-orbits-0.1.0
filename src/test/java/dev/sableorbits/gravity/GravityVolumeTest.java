package dev.sableorbits.gravity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class GravityVolumeTest {
    private final GravityVolume scanner = new GravityVolume();

    @Test void closedRoomStopsAtWallsAndIgnoresDisconnectedRegions() {
        var room = scanner.scan(6, (x, y, z) ->
                (Math.abs(x) < 2 && Math.abs(z) < 2 && y >= 1 && y <= 3) || x > 3);
        assertEquals(27, room.cardinality());
        assertTrue(room.get(GravityVolume.index(1, 3, -1)));
        assertFalse(room.get(GravityVolume.index(4, 2, 0)));
    }

    @Test void leakBlockedOutletAndOpenSkyDoNotCreatePartialMasks() {
        assertTrue(scanner.scan(6, (x, y, z) -> true).isEmpty());
        assertTrue(scanner.scan(6, (x, y, z) -> false).isEmpty());
        assertTrue(scanner.scan(6, (x, y, z) -> y == 1 && z == 0).isEmpty());
        assertTrue(scanner.scan(6, (x, y, z) -> x == 0 && z == 0 && y > 0 && y <= 7).isEmpty());
        assertEquals(6, scanner.scan(6, (x, y, z) -> x == 0 && z == 0 && y > 0 && y <= 6).cardinality());
    }

    @Test void maximumVolumeIsInclusiveButOversizedChambersAreRejected() {
        GravityVolume.Passage cube = (x, y, z) -> x >= -8 && x < 8 && y >= -8 && y < 8 && z >= -8 && z < 8;
        assertEquals(4096, scanner.scan(16, cube).cardinality());
        assertTrue(scanner.scan(16, (x, y, z) -> cube.passable(x, y, z) || x == 8 && y == 0 && z == 0).isEmpty());
        assertTrue(scanner.scan(16, (x, y, z) -> y == 1 && z == 0 && x >= 0).isEmpty());
    }

    @Test void masksAreBoundedAndPreviousCabinsDoNotLeakIntoAnotherScan() {
        var mask = scanner.scan(5, (x, y, z) -> x == 0 && y == 1 && z == 0);
        var stored = GravityVolume.decode(mask.toLongArray());
        assertTrue(scanner.scan(5, (x, y, z) -> true).isEmpty());
        assertEquals(1, stored.cardinality());
        long[] tooLarge = new long[600];
        tooLarge[0] = 1;
        assertTrue(GravityVolume.decode(tooLarge).isEmpty());
        long[] tooDense = new long[65];
        java.util.Arrays.fill(tooDense, -1L);
        assertTrue(GravityVolume.decode(tooDense).isEmpty());
    }
}
