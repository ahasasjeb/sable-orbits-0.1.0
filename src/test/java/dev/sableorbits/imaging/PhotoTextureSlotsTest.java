package dev.sableorbits.imaging;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class PhotoTextureSlotsTest {
    private static final int CAPACITY = 128;

    private static final class Gallery {
        final Map<Integer, Integer> gpu = new HashMap<>();
        final Map<Integer, Integer> buffered = new HashMap<>();
        final PhotoTextureSlots<Integer> slots;
        int uploads, streamed;

        Gallery(int capacity) {
            slots = new PhotoTextureSlots<>(capacity, (slot, photo) -> {
                // Model deferred drawing: a buffered quad must keep its texture
                // until the frame ends, even when an unrelated photo is rendered.
                assertFalse(buffered.containsKey(slot));
                uploads++;
                gpu.put(slot, photo);
            });
        }

        void beginFrame() {
            buffered.clear();
            slots.beginFrame();
            uploads = streamed = 0;
        }

        int draw(int photo) {
            int slot = slots.acquire(photo);
            if (slot == PhotoTextureSlots.STREAM) {
                streamed++;
            } else {
                assertEquals(photo, gpu.get(slot));
                buffered.put(slot, photo);
            }
            return slot;
        }

        void draw(List<Integer> photos) {
            for (int photo : photos) draw(photo);
            assertTrue(gpu.entrySet().containsAll(buffered.entrySet()));
        }
    }

    @Test
    void warmGalleriesDoNotUploadAgain() {
        for (int count : new int[]{64, 65, 96, CAPACITY}) {
            var gallery = new Gallery(CAPACITY);
            var photos = IntStream.range(0, count).boxed().toList();
            for (int frame = 0; frame < 4; frame++) {
                gallery.beginFrame();
                gallery.draw(photos);
                assertEquals(frame == 0 ? count : 0, gallery.uploads);
                assertEquals(0, gallery.streamed);
                assertEquals(count, gallery.slots.size());
            }
        }
    }

    @Test
    void overflowDoesNotEvictEntireWorkingSetWhenOrderChanges() {
        for (int count : new int[]{CAPACITY + 1, 2 * CAPACITY}) {
            var gallery = new Gallery(CAPACITY);
            var photos = new ArrayList<>(IntStream.range(0, count).boxed().toList());
            for (int frame = 0; frame < 6; frame++) {
                if (frame == 2) Collections.reverse(photos);
                if (frame >= 3) Collections.shuffle(photos, new Random(frame));
                gallery.beginFrame();
                gallery.draw(photos);
                assertEquals(frame == 0 ? CAPACITY : 0, gallery.uploads);
                assertEquals(count - CAPACITY, gallery.streamed);
                assertEquals(CAPACITY, gallery.slots.size());
            }
        }
    }

    @Test
    void changedWorkingSetReclaimsStaleSlotsAfterOneFrame() {
        var gallery = new Gallery(4);
        gallery.beginFrame();
        gallery.draw(List.of(1, 2, 3, 4));

        gallery.beginFrame();
        // New views cannot evict yesterday's textures before they could be
        // needed later in this frame. Overflow must not overwrite pinned slots.
        gallery.draw(List.of(5, 1, 6, 2, 5));
        assertEquals(0, gallery.uploads);
        assertEquals(3, gallery.streamed);

        gallery.beginFrame();
        gallery.draw(List.of(5, 1, 6, 2, 5));
        assertEquals(2, gallery.uploads);
        assertEquals(0, gallery.streamed);

        gallery.beginFrame();
        gallery.draw(List.of(6, 5, 2, 1));
        assertEquals(0, gallery.uploads);
        assertEquals(0, gallery.streamed);
        assertEquals(4, gallery.slots.size());
    }

    @Test
    void cannotRecycleMultipleTimesWhileQuadsAreBuffered() {
        var gallery = new Gallery(2);
        gallery.beginFrame();
        int a = gallery.draw(1), b = gallery.draw(2);
        gallery.beginFrame();
        gallery.beginFrame();
        int c = gallery.draw(3), d = gallery.draw(4);
        assertEquals(a, c);
        assertEquals(b, d);
        assertEquals(PhotoTextureSlots.STREAM, gallery.draw(5));
        assertEquals(c, gallery.draw(3));
        assertEquals(2, gallery.uploads);
        assertEquals(1, gallery.streamed);
    }

    @Test
    void failedUploadDoesNotLoseAnOccupiedSlotIndex() {
        var slots = new PhotoTextureSlots<Integer>(2, (index, photo) -> {
            if (photo == 3) throw new IllegalStateException("upload failed");
        });
        slots.beginFrame();
        int a = slots.acquire(1), b = slots.acquire(2);
        slots.beginFrame();
        slots.beginFrame();
        assertThrows(IllegalStateException.class, () -> slots.acquire(3));
        assertEquals(2, slots.size());
        assertEquals(a, slots.acquire(1));
        assertEquals(b, slots.acquire(4));
        assertEquals(a, slots.acquire(1));
        assertEquals(b, slots.acquire(4));
    }

    @Test
    void equalPhotoKeysShareASlotAndClearReusesNames() {
        var gallery = new Gallery(2);
        gallery.beginFrame();
        int first = gallery.draw(1);
        assertEquals(first, gallery.draw(1));
        assertEquals(1, gallery.uploads);
        gallery.slots.clear();
        gallery.beginFrame();
        assertEquals(0, gallery.slots.size());
        assertEquals(0, gallery.draw(42));
        assertEquals(1, gallery.uploads);
    }
}
