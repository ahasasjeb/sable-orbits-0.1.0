package lvjia.nadir.gravity;

/** Lazy cache for the chunk columns touched by one local room scan. Never retained across scans. */
final class RoomChunks<T> {
    @FunctionalInterface
    interface Lookup<T> {
        T loaded(int chunkX, int chunkZ);
    }

    private static final Object MISSING = new Object();
    private final int minX, minZ, width;
    private final Lookup<T> lookup;
    private final Object[] chunks;
    private boolean disabled;

    RoomChunks(int x, int z, int reach, Lookup<T> lookup) {
        minX = (x - reach) >> 4;
        minZ = (z - reach) >> 4;
        width = ((x + reach) >> 4) - minX + 1;
        int height = ((z + reach) >> 4) - minZ + 1;
        chunks = new Object[width * height];
        this.lookup = lookup;
    }

    @SuppressWarnings("unchecked")
    T get(int x, int z) {
        if (disabled) return null;
        int cx = x >> 4, cz = z >> 4;
        int i = (cx - minX) + (cz - minZ) * width;
        Object known = chunks[i];
        if (known == null) {
            T found = lookup.loaded(cx, cz);
            chunks[i] = found == null ? MISSING : found;
            return found;
        }
        return known == MISSING ? null : (T) known;
    }

    // A potentially blocking ordinary-world lookup or a dynamic shape can run
    // world tasks. Do not reuse any previously resolved column after that.
    void disable() { disabled = true; }
}
