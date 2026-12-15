package dev.sableorbits;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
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

    record Entry(UUID id, Celestial type, Vector3d center, Quaternionf rotation, long pieces, int side) {
        boolean vanilla() {
            return type.side == 0;
        }
    }

    private record Nearby(double distance, Entry active, BeltData.Rock dormant) {}

    SystemSnapshot near(Vec3 viewer, Collection<BeltData.Rock> dormant) {
        List<Entry> visible = new ArrayList<>();
        var nearest = new PriorityQueue<Nearby>(Comparator.comparingDouble(Nearby::distance).reversed());
        for (Entry entry : entries) {
            if (!entry.type.fragment()) {
                visible.add(entry);
            } else if (entry.pieces != 0) {
                double distance = entry.center.distanceSquared(viewer.x, viewer.y, viewer.z);
                if (distance <= FRAGMENT_RANGE_SQUARED) {
                    nearest.add(new Nearby(distance, entry, null));
                    if (nearest.size() > MAX_FRAGMENTS) nearest.remove();
                }
            }
        }
        Vector3d anchor = new Vector3d();
        for (var rock : dormant) {
            double distance = rock.anchor(anchor).distanceSquared(viewer.x, viewer.y, viewer.z);
            if (distance > FRAGMENT_RANGE_SQUARED) continue;
            if (nearest.size() == MAX_FRAGMENTS) {
                if (distance >= nearest.element().distance) continue;
                nearest.remove();
            }
            nearest.add(new Nearby(distance, null, rock));
        }
        int firstFragment = visible.size();
        for (Nearby fragment : nearest) {
            if (fragment.active != null) {
                visible.add(fragment.active);
            } else {
                BeltData.Rock rock = fragment.dormant;
                visible.add(new Entry(rock.id(), rock.type(), rock.anchor(new Vector3d()),
                        new Quaternionf(rock.rotation()), rock.pieces(), 0));
            }
        }
        // Viewpoint changes can reorder the heap without changing a frozen player's visible bodies.
        visible.subList(firstFragment, visible.size()).sort(Comparator.comparing(Entry::id));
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
            } else if (entry.type == Celestial.WATER) {
                out.writeVarInt(entry.side);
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
                    type == Celestial.WATER ? in.readVarInt() : type.side);
        }));
    }

    @Override
    public Type<SystemSnapshot> type() {
        return TYPE;
    }
}
