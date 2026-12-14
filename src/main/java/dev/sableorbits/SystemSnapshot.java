package dev.sableorbits;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Small, dimension-local snapshots for bodies beyond Sable's chunk tracking range. */
record SystemSnapshot(List<Entry> entries) implements CustomPacketPayload {
    static Consumer<SystemSnapshot> clientHandler = snapshot -> {};
    static final Type<SystemSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "system"));
    static final StreamCodec<RegistryFriendlyByteBuf, SystemSnapshot> CODEC =
            StreamCodec.ofMember(SystemSnapshot::write, SystemSnapshot::read);

    record Entry(UUID id, Celestial type, Vector3d center, Quaternionf rotation, int side, long pieces) {
        boolean vanilla() {
            return side == 0;
        }
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeCollection(entries, (out, entry) -> {
            out.writeUUID(entry.id);
            out.writeEnum(entry.type);
            out.writeDouble(entry.center.x);
            out.writeDouble(entry.center.y);
            out.writeDouble(entry.center.z);
            out.writeQuaternion(entry.rotation);
            out.writeByte(entry.side);
            if (entry.vanilla()) out.writeLong(entry.pieces);
        });
    }

    private static SystemSnapshot read(RegistryFriendlyByteBuf buf) {
        return new SystemSnapshot(buf.readList(in -> {
            UUID id = in.readUUID();
            Celestial type = in.readEnum(Celestial.class);
            Vector3d center = new Vector3d(in.readDouble(), in.readDouble(), in.readDouble());
            Quaternionf rotation = in.readQuaternion();
            int side = in.readUnsignedByte();
            return new Entry(id, type, center, rotation, side, side == 0 ? in.readLong() : 0);
        }));
    }

    @Override
    public Type<SystemSnapshot> type() {
        return TYPE;
    }
}
