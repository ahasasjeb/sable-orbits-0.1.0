package lvjia.nadir.imaging;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One FIFO renderer per server. Nothing in this queue holds a level, ship or block entity. */
final class CameraQueue implements AutoCloseable {
    static final int CHUNK = 12288;
    private static final long MIB = 1024L * 1024;
    private static final int MAX_PER_ALBUM = 4;
    private final int maxJobs, maxResults;
    private final long maxShot, maxFrozen, maxPng;
    private final ThreadPoolExecutor worker;
    // Insertion order is also the order of the worker's queue.
    private final LinkedHashMap<Key, Job> pending = new LinkedHashMap<>();
    private final LinkedHashMap<Key, Job> results = new LinkedHashMap<>();
    private long frozenBytes, pngBytes;
    private boolean closed;

    record Print(int id, long tick, String band, byte[] pixels) {}

    /** Independent identity even if the same craft UUID appears in another save. No reference back to the craft. */
    static final class Album {
        volatile Print latest;
    }

    private record Key(Album album, int id) {}

    CameraQueue() {
        this(64, 32 * MIB, 128 * MIB, 128, 160 * MIB);
    }

    CameraQueue(int jobs, long shot, long frozen, int results, long png) {
        maxJobs = jobs;
        maxShot = shot;
        maxFrozen = frozen;
        maxResults = results;
        maxPng = png;
        worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(jobs),
                Thread.ofPlatform().name("Nadir camera").daemon(true).priority(Thread.MIN_PRIORITY).factory());
    }

    // Admissions and snapshotting are on the one server thread. The worker can only *free* capacity meanwhile.
    synchronized long captureBudget() {
        if (closed) throw new IllegalArgumentException("Camera server stopped");
        if (pending.size() >= maxJobs || frozenBytes >= maxFrozen)
            throw new IllegalArgumentException("Camera queue full; no exposure taken");
        return Math.min(maxShot, maxFrozen - frozenBytes);
    }

    synchronized void submit(Album album, int id, long tick, CameraFrame frame,
                             long bytes, Callable<CameraFrame.Photo> render) {
        if (bytes < 0 || bytes > captureBudget())
            throw new IllegalArgumentException("Camera snapshot exceeds available memory; no exposure taken");
        var key = new Key(album, id);
        if (pending.containsKey(key) || results.containsKey(key)) throw new IllegalArgumentException("Duplicate exposure");
        var job = new Job(key, tick, frame, bytes, render);
        pending.put(key, job);
        frozenBytes += bytes;
        worker.execute(job);
    }

    private final class Job implements Runnable {
        final Key key;
        final long tick, bytes;
        final CameraFrame frame;
        Callable<CameraFrame.Photo> render;
        Thread thread;
        boolean cancelled;
        CameraFrame.Photo photo;
        String error;

        Job(Key key, long tick, CameraFrame frame, long bytes, Callable<CameraFrame.Photo> render) {
            this.key = key;
            this.tick = tick;
            this.frame = frame;
            this.bytes = bytes;
            this.render = render;
        }

        @Override public void run() {
            Callable<CameraFrame.Photo> work;
            synchronized (CameraQueue.this) {
                if (cancelled) return;
                thread = Thread.currentThread();
                work = render;
                render = null; // Completed jobs in the album must not keep their frozen scene.
            }
            CameraFrame.Photo out = null;
            String problem = "Camera render failed";
            try {
                out = work.call();
            } catch (Exception e) {
                if (e.getMessage() != null) problem += ": " + e.getMessage();
            } finally {
                synchronized (CameraQueue.this) {
                    thread = null;
                    pending.remove(key);
                    frozenBytes -= bytes;
                    if (!cancelled) {
                        photo = out;
                        if (out == null) error = problem;
                        else key.album.latest = new Print(key.id, tick, band(), out.print());
                        retain(this);
                    }
                }
            }
        }

        String band() { return frame.band.name().toLowerCase(Locale.ROOT); }
        long pngBytes() { return photo == null ? 0 : photo.png().length; }
    }

    // FIFO result eviction, separately from captures. Looking at other people's albums can't pin memory.
    private void retain(Job job) {
        results.put(job.key, job);
        pngBytes += job.pngBytes();
        int n = 0;
        Key oldest = null;
        for (var key : results.keySet()) {
            if (key.album != job.key.album) continue;
            if (n++ == 0) oldest = key;
        }
        if (n > MAX_PER_ALBUM) pngBytes -= results.remove(oldest).pngBytes();
        while (results.size() > maxResults || pngBytes > maxPng) pngBytes -= results.pollFirstEntry().getValue().pngBytes();
    }

    synchronized boolean pending(Album album, int id) {
        var job = pending.get(new Key(album, id));
        return job != null && !job.cancelled;
    }

    private Job find(Album album, int id) {
        var key = new Key(album, id);
        var job = results.get(key);
        if (job == null) job = pending.get(key);
        if (job == null || job.cancelled) throw new IllegalArgumentException("Exposure missing or expired");
        if (job.error != null) throw new IllegalArgumentException(job.error);
        return job;
    }

    synchronized Map<String, Object> status(Album album, int id) {
        var job = find(album, id);
        var photo = job.photo;
        int position = 0;
        if (photo == null && job.thread == null) {
            for (var entry : pending.values()) {
                if (!entry.cancelled && entry.thread == null) ++position;
                if (entry == job) break;
            }
        }
        int bytes = photo == null ? 0 : photo.png().length;
        var scope = job.frame.telescope;
        return Map.ofEntries(Map.entry("id", id), Map.entry("tick", job.tick), Map.entry("width", job.frame.width),
                Map.entry("height", job.frame.height), Map.entry("fov", job.frame.fov), Map.entry("band", job.band()),
                Map.entry("stage", photo != null ? "ready" : position == 0 ? "rendering" : "queued"),
                Map.entry("queuePosition", position), Map.entry("progress", photo == null ? job.frame.progress : 100),
                Map.entry("bytes", bytes), Map.entry("chunks", (bytes + CHUNK - 1) / CHUNK),
                Map.entry("preview", photo == null ? List.of() : photo.preview()),
                Map.entry("sunSensor", job.frame.sunSensor),
                Map.entry("telescope", scope == null ? Map.of() : Map.of("target", scope.target(),
                        "distance", scope.distance(), "pixels", photo == null ? 0 : photo.targetPixels())),
                Map.entry("horizontalFov", job.frame.fov), Map.entry("eye", job.frame.eye()),
                Map.entry("forward", job.frame.forward()), Map.entry("up", job.frame.up()), Map.entry("right", job.frame.right()));
    }

    synchronized byte[] read(Album album, int id, int index) {
        var photo = find(album, id).photo;
        if (photo == null) throw new IllegalArgumentException("Exposure in progress");
        byte[] png = photo.png();
        if (index < 1 || index > (png.length + CHUNK - 1) / CHUNK) throw new IllegalArgumentException("Invalid chunk index");
        return Arrays.copyOfRange(png, (index - 1) * CHUNK, Math.min(png.length, index * CHUNK));
    }

    byte[] readPixels(Album album, int id, int x, int y, int w, int h) {
        final Job job;
        final CameraFrame.Photo photo;
        synchronized (this) {
            job = find(album, id);
            photo = job.photo;
            if (photo == null) throw new IllegalArgumentException("Exposure in progress");
        }
        // Decoding touches at most 79 scanlines, using the existing immutable PNG bytes.
        // Do not hold the queue lock while inflating; the worker can publish other photos.
        return PngPixels.read(photo.png(), photo.rowOffsets(), job.frame.width, job.frame.height, x, y, w, h);
    }

    private void cancel(Job job) {
        job.cancelled = true;
        if (job.thread != null) {
            // The scene still counts against the budget until the renderer actually exits.
            job.thread.interrupt();
        } else {
            worker.remove(job);
            job.render = null;
            pending.remove(job.key);
            frozenBytes -= job.bytes;
        }
    }

    synchronized void discard(Album album) {
        for (var job : List.copyOf(pending.values())) if (job.key.album == album) cancel(job);
        for (var it = results.values().iterator(); it.hasNext();) {
            var job = it.next();
            if (job.key.album == album) {
                pngBytes -= job.pngBytes();
                it.remove();
            }
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        for (var job : List.copyOf(pending.values())) cancel(job);
        results.clear();
        pngBytes = 0;
        worker.shutdownNow();
    }
}
