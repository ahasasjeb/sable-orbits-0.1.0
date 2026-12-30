package lvjia.nadir.network;

import lvjia.nadir.Nadir;
import lvjia.nadir.satellite.SolarTracking;
import lvjia.nadir.universe.BeltData;
import lvjia.nadir.universe.Celestial;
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
public record SystemSnapshot(List<Entry> entries) implements CustomPacketPayload {
    private static final double FRAGMENT_RANGE_SQUARED = 512 * 512;
    private static final int MAX_FRAGMENTS = 64;
    public static Consumer<SystemSnapshot> clientHandler = snapshot -> {};
    public static final Type<SystemSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Nadir.ID, "system"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SystemSnapshot> CODEC =
            StreamCodec.ofMember(SystemSnapshot::write, SystemSnapshot::read);

    public record Entry(UUID id, Celestial type, Vector3d center, Quaternionf rotation, long pieces, int side, int jets,
                 SolarTracking.Panels panels) {
        public Entry(UUID id, Celestial type, Vector3d center, Quaternionf rotation, long pieces, int side) {
            this(id, type, center, rotation, pieces, side, 0, null);
        }

        public Quaternionf panelRotation(Vector3d sun, int wing) {
            if (panels == null) return SolarTracking.orientation(sun, center, rotation, wing);
            return new Quaternionf(panels.wing(wing).rotation());
        }

        public boolean vanilla() {
            return type.side == 0;
        }
    }

    private record Nearby(double distance, Entry active, BeltData.Rock dormant) {}

    public SystemSnapshot near(Vec3 viewer, Collection<BeltData.Rock> dormant) {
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
            if (entry.type == Celestial.SATELLITE) {
                out.writeByte((int) entry.pieces);
                out.writeByte(entry.jets);
                out.writeBoolean(entry.panels != null);
                if (entry.panels != null) {
                    out.writeFloat(entry.panels.left().pitch());
                    out.writeFloat(entry.panels.left().tilt());
                    out.writeFloat(entry.panels.right().pitch());
                    out.writeFloat(entry.panels.right().tilt());
                }
            } else if (entry.vanilla()) {
                out.writeLong(entry.pieces);
            } else {
                // Ordinary bodies also need their actual geometry; old plots were not enlarged.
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
            if (type == Celestial.SATELLITE) {
                int pieces = in.readUnsignedByte(), jets = in.readUnsignedByte();
                var panels = in.readBoolean() ? new SolarTracking.Panels(
                        new SolarTracking.Angles(in.readFloat(), in.readFloat()),
                        new SolarTracking.Angles(in.readFloat(), in.readFloat())) : null;
                return new Entry(id, type, center, rotation, pieces, 0, jets, panels);
            }
            return new Entry(id, type, center, rotation, type.side == 0 ? in.readLong() : 0,
                    type.side == 0 ? 0 : in.readVarInt());
        }));
    }

    @Override
    public Type<SystemSnapshot> type() {
        return TYPE;
    }
}
