package dev.sableorbits.gravity;

import java.util.BitSet;

/** Bounded six-neighbour flood from the air outlet above the generator. */
final class GravityVolume {
    static final int MIN_RADIUS = 2, MAX_RADIUS = 16, MAX_CELLS = 4096;
    private static final int SIDE = 2 * MAX_RADIUS + 1;
    private static final int CAPACITY = SIDE * SIDE * SIDE;
    private static final int[] STEP = {1, -1, SIDE, -SIDE, SIDE * SIDE, -SIDE * SIDE};
    private final int[] queue = new int[MAX_CELLS];
    private final BitSet visited = new BitSet(CAPACITY);
    private final BitSet cells = new BitSet(CAPACITY);

    interface Passage {
        boolean passable(int x, int y, int z);
    }

    static int index(int x, int y, int z) {
        return (x + MAX_RADIUS) + SIDE * (y + MAX_RADIUS + SIDE * (z + MAX_RADIUS));
    }

    static boolean inside(int x, int y, int z, int radius) {
        return x * x + y * y + z * z <= radius * radius;
    }

    static BitSet decode(long[] words) {
        if (words.length > (CAPACITY + 63) / 64) return new BitSet();
        BitSet mask = BitSet.valueOf(words);
        if (mask.length() > CAPACITY || mask.cardinality() > MAX_CELLS) mask.clear();
        return mask;
    }

    // The returned scratch mask belongs to this level and is valid until the next scan.
    // Empty means no closed room. Never return a truncated room as sealed.
    BitSet scan(int radius, Passage passage) {
        cells.clear();
        // Most outdoor generators have a clear path to space on the first ray.
        if (!passage.passable(0, 1, 0)) return cells;
        for (int y = 2; y <= radius + 1; y++) {
            if (!passage.passable(0, y, 0)) break;
            if (y > radius) return cells;
        }
        visited.clear();
        visited.set(index(0, 1, 0));
        queue[0] = index(0, 1, 0);
        int tail = 1;
        for (int head = 0; head < tail; head++) {
            int cell = queue[head];
            int x = cell % SIDE - MAX_RADIUS;
            int y = cell / SIDE % SIDE - MAX_RADIUS;
            int z = cell / (SIDE * SIDE) - MAX_RADIUS;
            for (int face = 0; face < 6; face++) {
                int step = (face & 1) == 0 ? 1 : -1;
                int nx = face < 2 ? x + step : x;
                int ny = face / 2 == 1 ? y + step : y;
                int nz = face >= 4 ? z + step : z;
                boolean inside = inside(nx, ny, nz, radius);
                int next = cell + STEP[face];
                if (inside && visited.get(next)) continue;
                if (inside) visited.set(next);
                if (!passage.passable(nx, ny, nz)) continue;
                if (!inside || tail == MAX_CELLS) return cells;
                queue[tail++] = next;
            }
        }
        for (int i = 0; i < tail; i++) cells.set(queue[i]);
        return cells;
    }
}
