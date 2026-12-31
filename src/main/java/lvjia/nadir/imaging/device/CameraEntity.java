package lvjia.nadir.imaging.device;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.imaging.Camera;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.imaging.scene.CameraPose;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.Map;
import java.util.UUID;

public final class CameraEntity extends BlockEntity {
    private long serial;
    private UUID identity;
    private CameraRegistry.Device binding;

    public CameraEntity(BlockPos pos, BlockState state) {
        super(CameraDevices.ENTITY.get(), pos, state);
    }

    static void tick(Level level, BlockPos pos, BlockState state, CameraEntity entity) {
        // Do not claim a freshly constructed destination BE inside Sable's synchronous copy.
        // On its first server tick the NBT and assembly callback have already finished.
        if (entity.binding == null && level instanceof ServerLevel server) entity.claim(server);
    }

    /** Stale peripheral wraps must never create a new identity or load a chunk. */
    public ServerLevel requireAttached() {
        if (isRemoved() || !(level instanceof ServerLevel server) || !server.getServer().isSameThread())
            throw new IllegalArgumentException("Camera detached");
        var pos = new ChunkPos(worldPosition);
        var container = SubLevelContainer.getContainer(server);
        var chunk = container != null && container.inBounds(pos) ? container.getChunk(pos)
                : server.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk == null || chunk.getBlockEntities().get(worldPosition) != this)
            throw new IllegalArgumentException("Camera detached");
        return server;
    }

    private CameraRegistry.Device claim(ServerLevel server) {
        var registry = CameraRegistry.get(server);
        var owner = CameraRegistry.Owner.of(server, worldPosition);
        if (registry.owns(binding, owner)) return binding;
        bind(registry.claim(serial, identity, owner));
        return binding;
    }

    private void bind(CameraRegistry.Device device) {
        binding = device;
        if (serial == device.serial && device.identity.equals(identity)) return;
        serial = device.serial;
        identity = device.identity;
        setChanged();
    }

    void beforeMove(ServerLevel from) {
        claim(from);
    }

    /** Only invoked by Sable itself after the copied NBT reached this destination. */
    void afterMove(ServerLevel from, BlockPos source, ServerLevel to) {
        if (from.getServer() != to.getServer()) return;
        var registry = CameraRegistry.get(to);
        var device = registry.move(serial, identity, CameraRegistry.Owner.of(from, source),
                CameraRegistry.Owner.of(to, worldPosition));
        if (device != null) {
            bind(device);
            setChanged();
        }
    }

    public String id() { return claim(requireAttached()).id(); }
    public Camera camera() { return claim(requireAttached()).camera; }

    public int capture(CameraFrame.Band band, int w, int h, double fov, double yaw, double pitch, double roll) {
        var server = requireAttached();
        var device = claim(server);
        var pose = CameraPose.of(server, worldPosition, getBlockState().getValue(CameraBlock.FACING), yaw, pitch, roll);
        int id = device.camera.capture(server, pose, band, w, h, fov);
        CameraRegistry.get(server).accepted(device, id);
        return id;
    }

    public Map<String, Object> pose() { return pose(0, 0, 0); }

    public Map<String, Object> pose(double yaw, double pitch, double roll) {
        var server = requireAttached();
        var device = claim(server);
        var facing = getBlockState().getValue(CameraBlock.FACING);
        var pose = CameraPose.of(server, worldPosition, facing, yaw, pitch, roll);
        var q = pose.rotation();
        return Map.of("id", device.id(), "dimension", server.dimension().location().toString(),
                "orbital", pose.orbital(),
                "facing", facing.getName(), "tick", server.getGameTime(), "eye", vector(pose.eye()),
                "forward", vector(q.transform(new Vector3d(0, 0, -1))),
                "up", vector(q.transform(new Vector3d(0, 1, 0))),
                "right", vector(q.transform(new Vector3d(1, 0, 0))),
                "rotation", Map.of("x", q.x, "y", q.y, "z", q.z, "w", q.w));
    }

    private static Map<String, Double> vector(Vector3d value) {
        return Map.of("x", value.x, "y", value.y, "z", value.z);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.saveAdditional(tag, lookup);
        if (serial > 0 && identity != null) {
            tag.putLong("Serial", serial);
            tag.putUUID("Identity", identity);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.loadAdditional(tag, lookup);
        serial = tag.getLong("Serial");
        identity = tag.hasUUID("Identity") ? tag.getUUID("Identity") : null;
        binding = null;
    }
}
