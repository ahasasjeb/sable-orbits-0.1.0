package dev.sableorbits.imaging.device;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.imaging.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-wide device ownership and independent albums. No block entity or chunk is kept alive by a photograph. */
@EventBusSubscriber(modid = SableOrbits.ID)
public final class CameraRegistry extends SavedData {
    private static final String FILE = "sable_orbits_cameras";
    private static final Factory<CameraRegistry> FACTORY = new Factory<>(CameraRegistry::new, CameraRegistry::load, null);

    // A Sable plot may move in real space or be allocated a new storage slot. Its own UUID and
    // the block's position relative to the plot center, not that storage address, identify the owner.
    record Owner(String dimension, UUID plot, long pos) {
        static Owner of(ServerLevel level, BlockPos pos) {
            var body = Sable.HELPER.getContaining(level, pos);
            return new Owner(level.dimension().location().toString(), body == null ? null : body.getUniqueId(),
                    (body == null ? pos : pos.subtract(body.getPlot().getCenterBlock())).asLong());
        }
    }

    private record Plot(String dimension, UUID id) {}

    static final class Device {
        final long serial;
        final UUID identity;
        final Camera camera = new Camera();
        private Owner owner;

        Device(long serial, UUID identity, Owner owner) {
            this.serial = serial;
            this.identity = identity;
            this.owner = owner;
        }

        String id() { return "#cam-" + Long.toString(serial, 36); }
    }

    private final Map<Long, Device> devices = new LinkedHashMap<>();
    private final Map<Owner, Device> owners = new HashMap<>();
    private final Map<Plot, Set<Device>> mounted = new HashMap<>();
    private final Map<ServerSubLevelContainer, Boolean> observed = new WeakHashMap<>();
    // Only the newest accepted exposure per device needs watching. FIFO means all earlier
    // exposures have left the worker by the time it has finished; unloaded devices still flush.
    private final Map<Device, Integer> processing = new HashMap<>();
    private long next = 1;

    static CameraRegistry get(ServerLevel level) {
        var registry = level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, FILE);
        registry.observe(level);
        return registry;
    }

    private static CameraRegistry existing(MinecraftServer server) {
        return server.overworld().getDataStorage().get(FACTORY, FILE);
    }

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        var registry = existing(event.getServer());
        if (registry != null) for (var level : event.getServer().getAllLevels()) registry.observe(level);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 4 == 0) {
            var registry = existing(event.getServer());
            if (registry != null) registry.flush();
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        // Camera's HIGHEST priority listener closes the worker first, so no later completion
        // can race the final save. The already completed printable preview is not cleared.
        var registry = existing(event.getServer());
        if (registry != null) registry.flush();
    }

    private void observe(ServerLevel level) {
        var container = SubLevelContainer.getContainer(level);
        if (container == null || observed.putIfAbsent(container, Boolean.TRUE) != null) return;
        String dimension = level.dimension().location().toString();
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelRemoved(SubLevel body, SubLevelRemovalReason reason) {
                if (reason == SubLevelRemovalReason.REMOVED)
                    removePlot(dimension, body.getUniqueId());
            }
        });
    }

    private void index(Device device) {
        devices.put(device.serial, device);
        owners.put(device.owner, device);
        addMounted(device);
    }

    private void addMounted(Device device) {
        if (device.owner.plot != null)
            mounted.computeIfAbsent(new Plot(device.owner.dimension, device.owner.plot), ignored -> new HashSet<>()).add(device);
    }

    private void unindexOwner(Device device) {
        owners.remove(device.owner, device);
        if (device.owner.plot == null) return;
        var key = new Plot(device.owner.dimension, device.owner.plot);
        var group = mounted.get(key);
        if (group != null && group.remove(device) && group.isEmpty()) mounted.remove(key);
    }

    boolean owns(Device device, Owner owner) {
        return device != null && device.owner.equals(owner) && owners.get(owner) == device;
    }

    Device claim(long serial, UUID identity, Owner owner) {
        var device = devices.get(serial);
        if (owns(device, owner) && device.identity.equals(identity)) return device;

        // A copied NBT tag (even one whose old owner was destroyed) never earns that ID or album.
        // Only the explicit Sable move below may change the owner of an existing identity.
        var previous = owners.get(owner);
        if (previous != null) remove(previous);
        if (next <= 0 || next == Long.MAX_VALUE) throw new IllegalArgumentException("Camera IDs exhausted");
        while (devices.containsKey(next)) {
            if (++next == Long.MAX_VALUE) throw new IllegalArgumentException("Camera IDs exhausted");
        }
        device = new Device(next++, UUID.randomUUID(), owner);
        index(device);
        setDirty();
        return device;
    }

    Device move(long serial, UUID identity, Owner from, Owner to) {
        var device = devices.get(serial);
        if (!owns(device, from) || !device.identity.equals(identity)) return null;
        if (from.equals(to)) return device;
        var previous = owners.get(to);
        if (previous != null) remove(previous);
        unindexOwner(device);
        device.owner = to;
        owners.put(to, device);
        addMounted(device);
        setDirty();
        return device;
    }

    void removeAt(Owner owner) {
        var device = owners.get(owner);
        if (device != null) remove(device);
    }

    void removePlot(String dimension, UUID plot) {
        var group = mounted.get(new Plot(dimension, plot));
        if (group != null) for (var device : Set.copyOf(group)) remove(device);
    }

    private void remove(Device device) {
        devices.remove(device.serial, device);
        unindexOwner(device);
        processing.remove(device);
        device.camera.discard();
        setDirty();
    }

    void accepted(Device device, int id) {
        processing.put(device, id);
    }

    void flush() {
        for (var it = processing.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var camera = entry.getKey().camera;
            if (camera.newPrint()) setDirty();
            if (!camera.pending(entry.getValue())) {
                // A render can finish after the first newPrint() test but before pending().
                if (camera.newPrint()) setDirty();
                it.remove();
            }
        }
    }

    static CameraRegistry load(CompoundTag tag, HolderLookup.Provider ignored) {
        var registry = new CameraRegistry();
        registry.next = Math.max(1, tag.getLong("next"));
        var identities = new HashSet<UUID>();
        for (Tag item : tag.getList("devices", Tag.TAG_COMPOUND)) {
            var record = (CompoundTag) item;
            long serial = record.getLong("serial");
            if (serial <= 0 || serial == Long.MAX_VALUE || !record.hasUUID("identity")
                    || !record.contains("dimension", Tag.TAG_STRING) || !record.contains("pos", Tag.TAG_LONG)) continue;
            var identity = record.getUUID("identity");
            var owner = new Owner(record.getString("dimension"), record.hasUUID("plot") ? record.getUUID("plot") : null,
                    record.getLong("pos"));
            if (registry.devices.containsKey(serial) || registry.owners.containsKey(owner) || !identities.add(identity)) continue;
            var device = new Device(serial, identity, owner);
            device.camera.loadPrint(record);
            registry.index(device);
            registry.next = Math.max(registry.next, serial + 1);
        }
        return registry;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider ignored) {
        tag.putLong("next", next);
        var records = new ListTag();
        for (var device : devices.values()) {
            var record = new CompoundTag();
            record.putLong("serial", device.serial);
            record.putUUID("identity", device.identity);
            record.putString("dimension", device.owner.dimension);
            if (device.owner.plot != null) record.putUUID("plot", device.owner.plot);
            record.putLong("pos", device.owner.pos);
            var print = device.camera.printable();
            if (print != null) record.put("print", print);
            records.add(record);
        }
        tag.put("devices", records);
        return tag;
    }
}
