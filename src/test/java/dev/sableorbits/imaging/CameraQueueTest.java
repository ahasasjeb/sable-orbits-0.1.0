package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class CameraQueueTest {
    private static CameraFrame frame() {
        return new CameraFrame(CameraFrame.Band.OPTICAL, 17, 19, 50, new Vector3d(), new Quaterniond(), new Vector3d());
    }
    private static CameraFrame.Photo photo(int n) {
        byte[] png = new byte[n];
        png[n - 1] = (byte) n;
        return new CameraFrame.Photo(png, List.of(), new byte[CameraFrame.PRINT_BYTES]);
    }
    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "render worker did not advance");
    }
    private static void ready(CameraQueue queue, CameraQueue.Album album, int id) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!queue.status(album, id).get("stage").equals("ready")) {
            assertTrue(System.nanoTime() < deadline, "render did not finish");
            Thread.sleep(1);
        }
    }

    @Test void serialAcrossCraftAndWithinOneCraftWithoutRetiming() throws Exception {
        var a = new CameraQueue.Album();
        var b = new CameraQueue.Album();
        var started = new CountDownLatch(1);
        var go = new CountDownLatch(1);
        var order = new ArrayList<Integer>();
        try (var queue = new CameraQueue()) {
            queue.submit(a, 1, 124, frame(), 10, () -> { started.countDown(); await(go); order.add(1); return photo(1); });
            await(started);
            queue.submit(b, 1, 124, frame(), 10, () -> { order.add(2); return photo(2); });
            queue.submit(a, 2, 144, frame(), 10, () -> { order.add(3); return photo(3); });
            assertEquals("rendering", queue.status(a, 1).get("stage"));
            assertTrue(queue.pending(a, 1));
            assertTrue(queue.pending(b, 1));
            assertTrue(queue.pending(a, 2));
            assertFalse(queue.pending(b, 2));
            var waiting = queue.status(b, 1);
            assertEquals("queued", waiting.get("stage"));
            assertEquals(0, waiting.get("progress"));
            assertEquals(1, waiting.get("queuePosition"));
            assertEquals(2, queue.status(a, 2).get("queuePosition"));
            assertThrows(IllegalArgumentException.class, () -> queue.read(b, 1, 1));
            go.countDown();
            ready(queue, a, 2);
            assertEquals(List.of(1, 2, 3), order);
            assertFalse(queue.pending(a, 1));
            assertFalse(queue.pending(b, 1));
            assertFalse(queue.pending(a, 2));
            assertEquals(124L, queue.status(a, 1).get("tick"));
            assertEquals(124L, queue.status(b, 1).get("tick"));
            var end = queue.status(a, 2);
            assertEquals(144L, end.get("tick"));
            assertEquals(17, end.get("width"));
            assertEquals(19, end.get("height"));
            assertEquals(0, end.get("queuePosition"));
            assertEquals(100, end.get("progress"));
            assertArrayEquals(new byte[]{0, 2}, queue.read(b, 1, 1));
            assertArrayEquals(new byte[]{1}, queue.read(a, 1, 1));
            assertEquals(2, a.latest.id());
            assertEquals(144L, a.latest.tick());
        } finally { go.countDown(); }
    }

    @Test void countAndByteAdmissionReleaseOnlyWhenSafe() throws Exception {
        var active = new CameraQueue.Album();
        var queued = new CameraQueue.Album();
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var cleanup = new CountDownLatch(1);
        var shouldNotRun = new AtomicBoolean();
        try (var q = new CameraQueue(2, 10, 16, 8, 100)) {
            q.submit(active, 1, 1, frame(), 8, () -> {
                started.countDown();
                try { cleanup.await(); }
                catch (InterruptedException expected) { interrupted.countDown(); cleanup.await(); }
                return photo(1);
            });
            await(started);
            assertEquals(8, q.captureBudget());
            assertThrows(IllegalArgumentException.class, () -> q.submit(queued, 1, 10, frame(), 9, () -> photo(1)));
            q.submit(queued, 1, 11, frame(), 7, () -> { shouldNotRun.set(true); return photo(1); });
            assertThrows(IllegalArgumentException.class, q::captureBudget);
            q.discard(queued);
            assertEquals(8, q.captureBudget());
            q.discard(active);
            await(interrupted);
            assertFalse(q.pending(active, 1));
            assertEquals(8, q.captureBudget(), "cancelled running task still owns the captured scene");
            q.submit(queued, 2, 12, frame(), 8, () -> photo(1));
            assertThrows(IllegalArgumentException.class, q::captureBudget);
            cleanup.countDown();
            ready(q, queued, 2);
            assertEquals(10, q.captureBudget());
            assertFalse(shouldNotRun.get());
            assertNull(active.latest, "an interrupted result must not overwrite the printer");
        } finally { cleanup.countDown(); }
    }

    @Test void resultsBoundedByAlbumCountGlobalBytesAndGlobalCount() throws Exception {
        var a = new CameraQueue.Album();
        var b = new CameraQueue.Album();
        try (var q = new CameraQueue(10, 10, 100, 6, 12)) {
            for (int i = 1; i <= 5; i++) {
                q.submit(a, i, i, frame(), 1, () -> photo(1));
                ready(q, a, i);
            }
            assertThrows(IllegalArgumentException.class, () -> q.read(a, 1, 1));
            assertEquals(1, q.read(a, 2, 1).length);
            for (int i = 1; i <= 3; i++) {
                q.submit(b, i, i + 5, frame(), 1, () -> photo(1));
                ready(q, b, i);
            }
            assertThrows(IllegalArgumentException.class, () -> q.read(a, 2, 1));
            q.submit(b, 4, 9, frame(), 1, () -> photo(11));
            ready(q, b, 4);
            assertThrows(IllegalArgumentException.class, () -> q.read(a, 5, 1));
            assertEquals(5, a.latest.id(), "evicting a large PNG does not remove the printable copy");
            assertEquals(1, q.read(b, 3, 1).length);
            assertEquals(11, q.read(b, 4, 1).length);
        }
    }

    @Test void failureDoesNotStopFifoAndBinaryChunksKeepTheirBounds() throws Exception {
        var album = new CameraQueue.Album();
        int total = CameraQueue.CHUNK + 2;
        try (var q = new CameraQueue()) {
            q.submit(album, 1, 1, frame(), 1, () -> { throw new IOException("Geometry too complex"); });
            q.submit(album, 2, 21, frame(), 1, () -> photo(total));
            ready(q, album, 2);
            assertTrue(assertThrows(IllegalArgumentException.class, () -> q.status(album, 1)).getMessage().contains("too complex"));
            assertEquals(2, q.status(album, 2).get("chunks"));
            assertEquals(CameraQueue.CHUNK, q.read(album, 2, 1).length);
            assertArrayEquals(new byte[]{0, (byte) total}, q.read(album, 2, 2));
            assertThrows(IllegalArgumentException.class, () -> q.read(album, 2, 3));
            assertThrows(IllegalArgumentException.class, () -> q.read(album, 2, 0));
        }
    }

    @Test void shutdownStopsActiveCancelsWaitingAndIsolatesTheNextServer() throws Exception {
        var album = new CameraQueue.Album();
        var other = new CameraQueue.Album();
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        var ran = new AtomicBoolean();
        var q = new CameraQueue();
        try {
            q.submit(album, 1, 1, frame(), 1, () -> photo(1));
            ready(q, album, 1);
            var completed = album.latest;
            q.submit(album, 2, 21, frame(), 1, () -> {
                started.countDown();
                try { Thread.sleep(60_000); }
                finally { stopped.countDown(); }
                return photo(1);
            });
            await(started);
            q.submit(other, 1, 1, frame(), 1, () -> { ran.set(true); return photo(1); });
            q.close();
            await(stopped);
            assertThrows(IllegalArgumentException.class, q::captureBudget);
            assertThrows(IllegalArgumentException.class, () -> q.status(other, 1));
            assertFalse(ran.get());
            assertNull(other.latest);
            assertSame(completed, album.latest, "shutdown retains the finished print while cancelling newer exposures");
            assertEquals(1, album.latest.id());
        } finally { q.close(); }
        try (var restarted = new CameraQueue()) {
            assertThrows(IllegalArgumentException.class, () -> restarted.status(album, 1));
            restarted.submit(album, 1, 100, frame(), 1, () -> photo(1));
            ready(restarted, album, 1);
            assertEquals(100L, album.latest.tick());
        }
    }
}
