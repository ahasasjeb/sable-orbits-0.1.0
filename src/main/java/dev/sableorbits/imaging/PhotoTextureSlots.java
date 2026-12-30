package dev.sableorbits.imaging;

import java.util.LinkedHashMap;
import java.util.function.BiConsumer;

/** Lazy, bounded texture slots. Never recycle a slot while its vertices may be buffered. */
final class PhotoTextureSlots<K> {
    static final int STREAM = -1;
    private final int capacity;
    private final BiConsumer<Integer, K> upload;
    private final LinkedHashMap<K, Slot> slots = new LinkedHashMap<>(16, 0.75f, true);
    private long frame;

    private static final class Slot {
        final int index;
        long frame;

        Slot(int index, long frame) {
            this.index = index;
            this.frame = frame;
        }
    }

    PhotoTextureSlots(int capacity, BiConsumer<Integer, K> upload) {
        if (capacity < 1) throw new IllegalArgumentException("Expected at least one texture slot");
        this.capacity = capacity;
        this.upload = upload;
    }

    void beginFrame() {
        frame++;
    }

    int acquire(K photo) {
        Slot existing = slots.get(photo);
        if (existing != null) {
            existing.frame = frame;
            return existing.index;
        }

        int index;
        if (slots.size() < capacity) {
            index = slots.size();
            upload.accept(index, photo);
        } else {
            var oldest = slots.firstEntry();
            // Keep last frame's working set, too. Otherwise a gallery that exceeds
            // capacity can evict and upload every texture when the draw order changes.
            if (oldest.getValue().frame >= frame - 1) return STREAM;
            index = oldest.getValue().index;
            // Keep the slot accounting intact if an upload aborts the render.
            upload.accept(index, photo);
            slots.remove(oldest.getKey());
        }
        slots.put(photo, new Slot(index, frame));
        return index;
    }

    int size() {
        return slots.size();
    }

    void clear() {
        slots.clear();
        frame = 0;
    }
}
