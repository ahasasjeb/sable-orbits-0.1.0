package dev.sableorbits;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Small, dimension-local snapshots for bodies beyond Sable's chunk tracking range. */
record SystemSnapshot(List<Entry> entries) implements CustomPacketPayload {
    private static final double FRAGMENT_RANGE_SQUARED = 512 * 512;
    private static final int MAX_FRAGMENTS = 64;
    static Consumer<SystemSnapshot> clientHandler = snapshot -> {};
    static final Type<SystemSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "system"));
    static final StreamCodec<RegistryFriendlyByteBuf, SystemSnapshot> CODEC =
            StreamCodec.ofMember(SystemSnapshot::write, SystemSnapshot::read);

    record Entry(UUID id, Celestial type, Vector3d center, Quaternionf rotation, long pieces, boolean expanded) {
        boolean vanilla() {
            return type.side == 0;
        }
    }

    SystemSnapshot near(Vec3 viewer) {
        List<Entry> visible = new ArrayList<>();
        List<Entry> fragments = new ArrayList<>();
        for (Entry entry : entries) {
            if (!entry.type.fragment()) {
                visible.add(entry);
            } else if (entry.pieces != 0
                    && entry.center.distanceSquared(viewer.x, viewer.y, viewer.z) <= FRAGMENT_RANGE_SQUARED) {
                fragments.add(entry);
            }
        }
        if (fragments.size() > MAX_FRAGMENTS) {
            fragments.sort(Comparator.comparingDouble(e -> e.center.distanceSquared(viewer.x, viewer.y, viewer.z)));
            visible.addAll(fragments.subList(0, MAX_FRAGMENTS));
        } else {
            visible.addAll(fragments);
        }
        return new SystemSnapshot(visible);
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeCollection(entries, (out, entry) -> {
            out.writeUUID(entry.id);
            out.writeEnum(entry.type);
            out.writeDouble(entry.center.x);
            out.writeDouble(entry.center.y);
            out.writeDouble(entry.center.z);
            out.writeQuaternion(entry.rotation);
            if (entry.vanilla()) {
                out.writeLong(entry.pieces);
                out.writeBoolean(entry.expanded);
            }
        });
    }

    private static SystemSnapshot read(RegistryFriendlyByteBuf buf) {
        return new SystemSnapshot(buf.readList(in -> {
            UUID id = in.readUUID();
            Celestial type = in.readEnum(Celestial.class);
            Vector3d center = new Vector3d(in.readDouble(), in.readDouble(), in.readDouble());
            Quaternionf rotation = in.readQuaternion();
            return new Entry(id, type, center, rotation, type.side == 0 ? in.readLong() : 0,
                    type.side == 0 && in.readBoolean());
        }));
    }

    @Override
    public Type<SystemSnapshot> type() {
        return TYPE;
    }
}
