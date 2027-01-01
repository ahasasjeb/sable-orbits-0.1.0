package lvjia.nadir.imaging;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.imaging.scene.SceneCapture;
import lvjia.nadir.imaging.scene.CameraPose;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One physical camera's album and shutter, independent of its location or control mechanism.
 * Owners retain this object across chunk unloads; permanent destruction discards the album.
 */
public class Camera {
    private static final Map<MinecraftServer, CameraQueue> QUEUES = new IdentityHashMap<>();

    private static synchronized CameraQueue queue(MinecraftServer server) {
        return QUEUES.computeIfAbsent(server, ignored -> new CameraQueue());
    }

    static synchronized boolean hasQueue(MinecraftServer server) {
        return QUEUES.containsKey(server);
    }

    // NeoForge does not permit registering a subclass of a class with subscriber methods.
    // Keep event methods in a non-inherited subscriber, before either owner flushes its saved data.
    @EventBusSubscriber(modid = Nadir.ID)
    public static final class Lifecycle {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void stopping(ServerStoppingEvent event) {
            synchronized (Camera.class) {
                var queue = QUEUES.get(event.getServer());
                if (queue != null) queue.close();
            }
        }

        @SubscribeEvent
        public static void stopped(ServerStoppedEvent event) {
            synchronized (Camera.class) {
                var queue = QUEUES.remove(event.getServer());
                if (queue != null) queue.close();
            }
        }
    }

    private final CameraQueue.Album album = new CameraQueue.Album();
    private CameraQueue queue;
    private long lastTick = Long.MIN_VALUE;
    private int serial;
    private CameraQueue.Print saved, noticed;
    private CompoundTag lastPrint;

    public void loadPrint(CompoundTag tag) {
        var print = tag.getCompound("print");
        lastPrint = validPrint(print) ? print : null;
        serial = lastPrint == null ? 0 : print.getInt("id");
    }

    static boolean validPrint(CompoundTag print) {
        if (print.getInt("id") <= 0 || !print.contains("tick", Tag.TAG_LONG)
                || print.getByteArray("pixels").length != CameraFrame.PRINT_BYTES) return false;
        return switch (print.getString("band")) {
            case "optical", "infrared", "ultraviolet", "depth" -> true;
            default -> false;
        };
    }

    /** Used on the server thread to mark saved data dirty even if rendering finished after the last autosave. */
    public boolean newPrint() {
        var print = album.latest;
        if (noticed == print) return false;
        noticed = print;
        return true;
    }

    public CompoundTag printable() {
        var print = album.latest;
        if (print != null && saved != print) {
            lastPrint = new CompoundTag();
            lastPrint.putInt("id", print.id());
            lastPrint.putLong("tick", print.tick());
            lastPrint.putString("band", print.band());
            lastPrint.putByteArray("pixels", print.pixels());
            saved = print;
        }
        return lastPrint;
    }

    /** Expose from a physical lens anywhere in a loaded server dimension. */
    public final int capture(ServerLevel level, CameraPose pose,
                             CameraFrame.Band band, int w, int h, double fov) {
        requireServerThread(level);
        var container = SubLevelContainer.getContainer(level);
        var solar = container != null && pose.orbital() ? Nadir.system(level, container) : null;
        return expose(level, solar, container, pose.eye(), pose.rotation(), band, w, h, fov, null, Map.of(), null);
    }

    private static void requireServerThread(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalArgumentException("Camera shutter must run on the server thread");
        if (!level.getServer().isRunning()) throw new IllegalArgumentException("Camera server stopped");
    }

    // Both controller types use this one admission path, so capture and rendering limits
    // apply across dimensions, spacecraft, and cameras on the ground.
    protected final int expose(ServerLevel level, SolarSystem solar, ServerSubLevelContainer container,
                               Vector3d eye, Quaterniond rotation, CameraFrame.Band band,
                               int w, int h, double fov, Vector3d centerTarget, Map<String, Object> sunSensor,
                               Telescope telescope) {
        requireServerThread(level);
        long now = level.getGameTime();
        if (lastTick != Long.MIN_VALUE && now >= lastTick && now - lastTick < 20)
            throw new IllegalArgumentException("Camera cooldown: wait " + (20 - (now - lastTick)) + " ticks");
        double norm = rotation.lengthSquared();
        if (!eye.isFinite() || !rotation.isFinite() || !Double.isFinite(norm) || norm <= 1e-12)
            throw new IllegalArgumentException("Invalid camera pose");
        var service = queue(level.getServer());
        long budget = service.captureBudget();
        // Copy the lens pose once. Validate the requested projection and optional shutter guard
        // before freezing geometry, with no need to access the live sky or light.
        var frozenEye = new Vector3d(eye);
        var frozenRotation = new Quaterniond(rotation).normalize();
        var projection = new CameraFrame(band, w, h, fov, frozenEye, frozenRotation, new Vector3d(),
                CameraFrame.Background.SPACE, sunSensor, telescope);
        if (centerTarget != null && !projection.centered(centerTarget))
            throw new IllegalArgumentException("Camera target not centered");
        var scene = SceneCapture.capture(level, solar, container, frozenEye, frozenRotation, w, h, fov, budget,
                band == CameraFrame.Band.OPTICAL);
        var exposure = new CameraFrame(band, w, h, fov, frozenEye, frozenRotation, scene.light(), scene.background(),
                sunSensor, telescope);
        int id = serial == Integer.MAX_VALUE ? 1 : serial + 1;
        service.submit(album, id, now, exposure, scene.estimatedBytes(), () -> exposure.render(scene.geometry(band)));
        // Only accepted exposures occupy an ID, start a cooldown or incur the caller's power charge.
        queue = service;
        serial = id;
        lastTick = now;
        return id;
    }

    private CameraQueue active() {
        if (queue == null) throw new IllegalArgumentException("Exposure missing or expired");
        return queue;
    }

    /** Lightweight check for owners polling completed prints without building a Lua status table. */
    public boolean pending(int id) { return queue != null && queue.pending(album, id); }

    public Map<String, Object> status(int id) { return active().status(album, id); }
    public byte[] read(int id, int index) { return active().read(album, id, index); }

    public byte[] readPixels(int id, int x, int y, int w, int h) {
        return active().readPixels(album, id, x, y, w, h);
    }

    public void discard() {
        if (queue != null) queue.discard(album);
        queue = null;
        lastTick = Long.MIN_VALUE;
        album.latest = saved = noticed = null;
        lastPrint = null;
    }
}
