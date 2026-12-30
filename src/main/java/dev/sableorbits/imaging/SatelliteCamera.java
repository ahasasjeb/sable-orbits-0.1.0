package dev.sableorbits.imaging;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.imaging.scene.SceneCapture;
import dev.sableorbits.satellite.Satellite;
import dev.sableorbits.satellite.UserSatellites;
import dev.sableorbits.universe.Celestial;
import dev.sableorbits.universe.SolarSystem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.joml.Quaterniond;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Map;

/** Expose on the server thread at shutter time; only the processing of that exposure may be delayed. */
@EventBusSubscriber(modid = SableOrbits.ID)
public final class SatelliteCamera {
    private static final Map<MinecraftServer, CameraQueue> QUEUES = new IdentityHashMap<>();

    private static synchronized CameraQueue queue(MinecraftServer server) {
        return QUEUES.computeIfAbsent(server, ignored -> new CameraQueue());
    }

    @SubscribeEvent
    public static synchronized void stopping(ServerStoppingEvent event) {
        var queue = QUEUES.get(event.getServer());
        if (queue == null) return;
        // Close admission and cancel unfinished work under the queue lock. Already completed
        // album prints remain readable, and cancelled work can no longer replace them.
        queue.close();
        var space = event.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, SableOrbits.SPACE));
        if (space == null) return;
        // This event precedes the final world save. Closing without flushing would lose
        // prints completed since the previous flight update had marked SavedData dirty.
        Satellite.get(space).flushCameraPrint();
        for (var craft : UserSatellites.get(space).craft.values()) craft.flushCameraPrint();
    }

    @SubscribeEvent
    public static synchronized void stopped(ServerStoppedEvent event) {
        var queue = QUEUES.remove(event.getServer());
        if (queue != null) queue.close();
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

    public static Vector3d eye(ServerSubLevel body) {
        return eye(body, body.logicalPose());
    }

    private static Vector3d eye(ServerSubLevel body, Pose3dc pose) {
        return Celestial.center(body, pose, 1)
                .add(pose.orientation().transform(new Vector3d(-3.5, 3.5, -7).div(16)));
    }

    public int capture(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel body,
                       CameraFrame.Band band, int w, int h, double fov) {
        return capture(solar, container, body, band, w, h, fov, null);
    }

    public int capture(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel body,
                       CameraFrame.Band band, int w, int h, double fov, Vector3d centerTarget) {
        var level = container.getLevel();
        long now = level.getGameTime();
        if (lastTick != Long.MIN_VALUE && now >= lastTick && now - lastTick < 20)
            throw new IllegalArgumentException("Camera cooldown: wait " + (20 - (now - lastTick)) + " ticks");
        var service = queue(level.getServer());
        long budget = service.captureBudget();
        var pose = body.logicalPose();
        var rotation = new Quaterniond(pose.orientation());
        var eye = eye(body, pose);
        var sun = solar.sun(container);
        var exposure = new CameraFrame(band, w, h, fov, eye, rotation,
                sun == null ? new Vector3d() : SableOrbits.center(sun));
        if (centerTarget != null && !exposure.centered(centerTarget))
            throw new IllegalArgumentException("Camera target not centered");
        var scene = SceneCapture.capture(solar, container, body, eye, rotation, w, h, fov, budget);
        int id = serial == Integer.MAX_VALUE ? 1 : serial + 1;
        service.submit(album, id, now, exposure, scene.estimatedBytes(), () -> exposure.render(scene.geometry()));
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
