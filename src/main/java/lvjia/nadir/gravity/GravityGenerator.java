package lvjia.nadir.gravity;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.util.BitSet;
import java.util.Locale;

public final class GravityGenerator extends BlockEntity {
    public enum Mode {
        AUTO, OPEN, SEALED;

        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    static final int MIN_STRENGTH = 25, MAX_STRENGTH = 200;
    int serial;
    boolean enabled = true;
    int radius = 6;
    int strength = 100;
    Mode mode = Mode.AUTO;
    private final GravityFields.Bounds bounds = new GravityFields.Bounds();
    private final Vec3 localCenter;
    private Vec3 center;
    private SubLevel body;
    private boolean claimed, dirtyRoom = true;
    private BitSet room = new BitSet();

    public GravityGenerator(BlockPos pos, BlockState state) {
        super(GravityDevices.GENERATOR_ENTITY.get(), pos, state);
        localCenter = center = Vec3.atCenterOf(pos);
    }

    static void tick(Level level, BlockPos pos, BlockState state, GravityGenerator generator) {
        generator.update(level);
    }

    private void update(Level level) {
        var fields = level.getData(GravityFields.INDEX);
        if (!level.isClientSide) {
            identify();
            if (enabled && mode != Mode.OPEN && (dirtyRoom || (level.getGameTime() + serial) % 20 == 0)) {
                dirtyRoom = false;
                var found = scan(level, fields.scanner());
                if (!room.equals(found)) {
                    room.clear();
                    room.or(found);
                    sync();
                }
            }
        }
        if (!effective()) {
            bounds.remove(fields, this);
            return;
        }
        body = Sable.HELPER.getContaining(level, worldPosition);
        center = body == null ? localCenter : body.logicalPose().transformPosition(localCenter);
        bounds.update(fields, this, center, radius + (open() ? 0 : 1));
    }

    BitSet scan(Level level, GravityVolume scanner) {
        var pos = new BlockPos.MutableBlockPos();
        var chunks = roomChunks(level);
        return scanner.scan(radius, (x, y, z) -> {
            pos.setWithOffset(worldPosition, x, y, z);
            // An unknown neighbour is not proof of a hull. Never load plot chunks to check.
            if (level.isOutsideBuildHeight(pos)) return true;
            BlockState state;
            var chunk = chunks == null ? null : chunks.columns.get(pos.getX(), pos.getZ());
            if (chunk != null) {
                state = chunk.getBlockState(pos);
            } else {
                if (chunks != null) {
                    if (chunks.plot) return true;
                    // Ordinary columns which aren't fully ticking may change during a
                    // blocking lookup. Keep the old resolver for the rest of this scan.
                    chunks.columns.disable();
                }
                if (!level.hasChunkAt(pos)) return true;
                state = level.getBlockState(pos);
            }
            if (state.isAir()) return true;
            if (state.hasProperty(BlockStateProperties.OPEN)) return state.getValue(BlockStateProperties.OPEN);
            // The real level is still required for contextual/dynamic collision shapes.
            if (chunks != null && !chunks.plot && state.getBlock().hasDynamicShape()) chunks.columns.disable();
            return !state.isCollisionShapeFullBlock(level, pos);
        });
    }

    private record ScanColumns(RoomChunks<LevelChunk> columns, boolean plot) {}

    private ScanColumns roomChunks(Level level) {
        if (!(level instanceof ServerLevel server)) return null;
        var container = SubLevelContainer.getContainer(server);
        // Include the outside neighbour tested at the edge of the flood. Plot coordinates
        // stay fixed while the sublevel translates or rotates in physical space.
        int reach = radius + 1;
        int x = worldPosition.getX(), z = worldPosition.getZ();
        if (container != null && container.inBounds((x - reach) >> 4, (z - reach) >> 4)
                && container.inBounds((x + reach) >> 4, (z + reach) >> 4)) {
            // Sable's hasChunk and getChunk both resolve plot storage through this same lookup.
            // Missing plot columns can be cached as before, without loading them.
            return new ScanColumns(new RoomChunks<>(x, z, reach, (cx, cz) -> container.getChunk(new ChunkPos(cx, cz))), true);
        }
        return new ScanColumns(new RoomChunks<>(x, z, reach, (cx, cz) -> {
            // At a plot boundary or a transitioning ordinary chunk, preserve the exact
            // original hasChunkAt/getBlockState path instead of retaining uncertain data.
            if (container != null && container.inBounds(cx, cz)
                    || !server.getChunkSource().isPositionTicking(ChunkPos.asLong(cx, cz))
                    || !server.hasChunk(cx, cz)) return null;
            // Same first lookup as Level.getBlockState; only reuse the fully ticking column.
            return server.getChunk(cx, cz);
        }), false);
    }

    int cells() { return room.cardinality(); }
    Vec3 worldCenter() { return center; }
    boolean effective() { return enabled && (mode != Mode.SEALED || !room.isEmpty()); }
    boolean open() { return enabled && (mode == Mode.OPEN || mode == Mode.AUTO && room.isEmpty()); }

    boolean contains(Vec3 point) {
        if (isRemoved() || !effective() || body != null && body.isRemoved()) return false;
        if (open()) return center.distanceToSqr(point) <= radius * radius;
        if (center.distanceToSqr(point) > (radius + 1) * (radius + 1)) return false;
        Vec3 local = body == null ? point : body.logicalPose().transformPositionInverse(point);
        int x = (int) Math.floor(local.x) - worldPosition.getX();
        int y = (int) Math.floor(local.y + 1e-5) - worldPosition.getY();
        int z = (int) Math.floor(local.z) - worldPosition.getZ();
        return GravityVolume.inside(x, y, z, radius) && room.get(GravityVolume.index(x, y, z));
    }

    public void configure(boolean active, Mode mode, int radius, int strength) {
        radius = Math.clamp(radius, GravityVolume.MIN_RADIUS, GravityVolume.MAX_RADIUS);
        strength = Math.clamp(strength, MIN_STRENGTH, MAX_STRENGTH);
        if (this.enabled == active && this.mode == mode && this.radius == radius && this.strength == strength) return;
        dirtyRoom |= this.enabled != active || this.mode != mode || this.radius != radius;
        if (!active || mode == Mode.OPEN || this.radius != radius) room.clear();
        this.mode = mode;
        this.enabled = active;
        this.radius = radius;
        this.strength = strength;
        setChanged();
        sync();
    }

    private void sync() {
        if (level instanceof ServerLevel server)
            server.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override public void setRemoved() {
        unregister();
        super.setRemoved();
    }

    @Override public void onChunkUnloaded() {
        unregister();
        super.onChunkUnloaded();
    }

    private void unregister() {
        if (level == null) return;
        var fields = level.getExistingDataOrNull(GravityFields.INDEX);
        if (fields != null) bounds.remove(fields, this);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.saveAdditional(tag, lookup);
        tag.putInt("Serial", serial);
        tag.putBoolean("Disabled", !enabled);
        tag.putString("Mode", mode.key());
        tag.putInt("Radius", radius);
        tag.putInt("Strength", strength);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
        super.loadAdditional(tag, lookup);
        serial = tag.getInt("Serial");
        claimed = false;
        enabled = !tag.getBoolean("Disabled");
        mode = switch (tag.getString("Mode")) {
            case "open" -> Mode.OPEN;
            case "sealed" -> Mode.SEALED;
            default -> Mode.AUTO;
        };
        radius = Math.clamp(tag.getInt("Radius"), GravityVolume.MIN_RADIUS, GravityVolume.MAX_RADIUS);
        strength = Math.clamp(tag.getInt("Strength"), MIN_STRENGTH, MAX_STRENGTH);
        room = GravityVolume.decode(tag.getLongArray("Room"));
        dirtyRoom = true;
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        var tag = saveWithoutMetadata(lookup);
        // Only clients need the interior mask. Always derive it afresh when loading a save.
        if (!room.isEmpty()) tag.putLongArray("Room", room.toLongArray());
        return tag;
    }

    static String id(int serial) { return "#g-" + Integer.toString(serial, 36); }

    void identify() {
        if (claimed || !(level instanceof ServerLevel server)) return;
        Registry registry = Registry.get(server);
        String key = location();
        if (serial <= 0 || !key.equals(registry.owners.getString(id(serial)))) {
            // A moved block can reclaim an ID released by the source. Copies get a fresh ID.
            if (serial <= 0 || registry.owners.contains(id(serial))) {
                while (registry.owners.contains(id(registry.next))) registry.next++;
                serial = registry.next++;
            }
            registry.owners.putString(id(serial), key);
            registry.setDirty();
            setChanged();
        }
        claimed = true;
    }

    void release(ServerLevel level) {
        Registry registry = Registry.get(level);
        if (location().equals(registry.owners.getString(id(serial)))) {
            registry.owners.remove(id(serial));
            registry.setDirty();
        }
    }

    private String location() {
        return level.dimension().location() + "/" + worldPosition.asLong();
    }

    private static final class Registry extends SavedData {
        private int next = 1;
        private CompoundTag owners = new CompoundTag();

        static Registry get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(
                    new Factory<>(Registry::new, Registry::load, null), "sable_orbits_gravity");
        }

        static Registry load(CompoundTag tag, HolderLookup.Provider lookup) {
            Registry result = new Registry();
            result.next = Math.max(1, tag.getInt("Next"));
            result.owners = tag.getCompound("Owners");
            return result;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
            tag.putInt("Next", next);
            tag.put("Owners", owners.copy());
            return tag;
        }
    }
}
