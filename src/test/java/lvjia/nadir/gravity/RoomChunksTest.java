package lvjia.nadir.gravity;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

final class RoomChunksTest {
    private record Column(int x, int z) {}

    @Test void eachTouchedColumnIsResolvedOnceAcrossPositiveAndNegativeBoundaries() {
        var reads = new HashMap<Column, Integer>();
        var chunks = new RoomChunks<>(-16, 15, 17, (x, z) -> {
            var column = new Column(x, z);
            reads.merge(column, 1, Integer::sum);
            return column;
        });
        for (int x = -33; x <= 1; x++) {
            for (int z = -2; z <= 32; z++)
                assertEquals(new Column(x >> 4, z >> 4), chunks.get(x, z));
        }
        assertEquals(16, reads.size());
        assertTrue(reads.values().stream().allMatch(count -> count == 1));
    }

    @Test void missingAndReplacedChunksAreObservedOnTheNextScan() {
        var loaded = new HashMap<Column, String>();
        var reads = new int[1];
        RoomChunks.Lookup<String> lookup = (x, z) -> {
            reads[0]++;
            return loaded.get(new Column(x, z));
        };
        var first = new RoomChunks<>(15, 15, 17, lookup);
        assertNull(first.get(16, 15));
        assertNull(first.get(31, 0));
        assertEquals(1, reads[0], "Missing column must be cached too");
        loaded.put(new Column(1, 0), "new plot chunk");
        var second = new RoomChunks<>(15, 15, 17, lookup);
        assertEquals("new plot chunk", second.get(16, 15));
        assertEquals("new plot chunk", second.get(31, 0));
        loaded.put(new Column(1, 0), "replacement plot chunk");
        var third = new RoomChunks<>(15, 15, 17, lookup);
        assertEquals("replacement plot chunk", third.get(31, 0));
        loaded.clear();
        assertNull(new RoomChunks<>(15, 15, 17, lookup).get(16, 15));
        assertEquals(4, reads[0]);
    }

    @Test void largeCabinHasSameMaskWithFewColumnLookups() {
        var volume = new GravityVolume();
        int ox = 15, oz = -16;
        Map<Column, Integer> reads = new HashMap<>();
        var chunks = new RoomChunks<>(ox, oz, 17, (x, z) -> {
            var column = new Column(x, z);
            reads.merge(column, 1, Integer::sum);
            return column;
        });
        GravityVolume.Passage cabin = (x, y, z) -> Math.abs(x) <= 7
                && Math.abs(z) <= 7 && y >= 1 && y <= 12;
        var expected = (java.util.BitSet) volume.scan(16, cabin).clone();
        int[] checks = {0};
        var actual = volume.scan(16, (x, y, z) -> {
            checks[0]++;
            assertEquals(new Column((ox + x) >> 4, (oz + z) >> 4),
                    chunks.get(ox + x, oz + z));
            return cabin.passable(x, y, z);
        });
        assertEquals(2700, actual.cardinality());
        assertEquals(expected, actual);
        assertEquals(3882, checks[0]);
        assertEquals(4, reads.size());
        assertTrue(reads.values().stream().allMatch(count -> count == 1));
    }

    @Test void fallingBackNeverReusesAnyPreviouslyCachedColumn() {
        var reads = new int[1];
        var chunks = new RoomChunks<>(15, 15, 17, (x, z) -> {
            reads[0]++;
            return x == 0 ? "loaded" : null;
        });
        assertEquals("loaded", chunks.get(15, 15));
        assertNull(chunks.get(16, 15));
        chunks.disable();
        assertNull(chunks.get(15, 15), "Old loaded column must not survive fallback");
        assertNull(chunks.get(16, 15));
        assertNull(chunks.get(15, 16));
        assertEquals(2, reads[0], "Disabled cache must leave all further lookups to the original resolver");
    }
}
