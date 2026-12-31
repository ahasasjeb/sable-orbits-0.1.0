package lvjia.nadir.network;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.BeltData;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;

/** Physics state for the debug overlay. A null type denotes a player-built rigid body. */
public record OrbitFrame(List<Body> bodies) implements CustomPacketPayload {
    private static final int MAX_STRUCTURES = 16;
    private static final int MAX_FRAGMENTS = 12;
    private static final double FRAGMENT_RANGE_SQUARED = 256 * 256;
    public static final Type<OrbitFrame> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Nadir.ID, "orbit_frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OrbitFrame> CODEC =
            StreamCodec.ofMember(OrbitFrame::write, OrbitFrame::read);
    public static Consumer<OrbitFrame> clientHandler = frame -> {};

    public record Request() implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Nadir.ID, "request_orbits"));
        public static final Request INSTANCE = new Request();

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    public record Body(Celestial type, double mass, Vector3d position, Vector3d velocity, Celestial primary) {
        public Body(Celestial type, double mass, Vector3d position, Vector3d velocity) {
            this(type, mass, position, velocity, type == null ? null : type.primary);
        }
    }
    private record Nearby(double distance, Celestial type, Vector3d position, ServerSubLevel body, BeltData.Rock rock) {}

    public static OrbitFrame capture(ServerSubLevelContainer container, SolarSystem solar, Vec3 viewer) {
        var pipeline = container.physicsSystem().getPipeline();
        List<Body> bodies = new ArrayList<>();
        var structures = new PriorityQueue<ServerSubLevel>(Comparator.comparingDouble(b -> b.getMassTracker().getMass()));
        var fragments = new PriorityQueue<Nearby>(Comparator.comparingDouble(Nearby::distance).reversed());
        for (var body : container.getAllSubLevels()) {
            if (body.isRemoved() || body.getMassTracker().isInvalid() || !OrbitalSpace.active(body)) continue;
            double mass = body.getMassTracker().getMass();
            if (mass <= 0 || !Double.isFinite(mass)) continue;
            Celestial type = solar.typeOf(body);
            // Player satellites compete for the same bounded prediction slots as
            // other custom builds. Do not replace the single named satellite.
            if (type == null || type == Celestial.SATELLITE && !body.getUniqueId().equals(solar.flight.id())) {
                structures.add(body);
                if (structures.size() > MAX_STRUCTURES) structures.remove();
                continue;
            }
            Vector3d position = Nadir.center(body);
            if (type.fragment()) {
                addNearby(fragments, viewer, type, position, body, null);
            } else {
                var primary = type.primary;
                if (type == Celestial.SATELLITE && solar.flight.target() != null
                        && container.getSubLevel(solar.flight.target()) instanceof ServerSubLevel host) {
                    primary = solar.typeOf(host);
                }
                bodies.add(new Body(type, mass, position, OrbitalSpace.velocity(body, pipeline, new Vector3d()), primary));
            }
        }
        for (var body : structures) {
            bodies.add(new Body(null, body.getMassTracker().getMass(), Nadir.center(body),
                    OrbitalSpace.velocity(body, pipeline, new Vector3d())));
        }
        for (var rock : solar.dormant()) {
            addNearby(fragments, viewer, rock.type(), rock.position(), null, rock);
        }
        for (Nearby fragment : fragments.stream().sorted(Comparator.comparingDouble(Nearby::distance)).toList()) {
            Vector3d velocity = fragment.body == null ? new Vector3d(fragment.rock.velocity())
                    : OrbitalSpace.velocity(fragment.body, pipeline, new Vector3d());
            double mass = fragment.body != null && fragment.type.belt() ? fragment.body.getMassTracker().getMass() : 0;
            bodies.add(new Body(fragment.type, mass, new Vector3d(fragment.position), velocity));
        }
        return new OrbitFrame(bodies);
    }

    private static void addNearby(PriorityQueue<Nearby> fragments, Vec3 viewer, Celestial type, Vector3d position,
                                  ServerSubLevel body, BeltData.Rock rock) {
        double distance = position.distanceSquared(viewer.x, viewer.y, viewer.z);
        if (distance > FRAGMENT_RANGE_SQUARED) return;
        if (fragments.size() == MAX_FRAGMENTS) {
            if (distance >= fragments.element().distance) return;
            fragments.remove();
        }
        fragments.add(new Nearby(distance, type, position, body, rock));
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeCollection(bodies, (out, body) -> {
            out.writeNullable(body.type, (buffer, type) -> buffer.writeEnum(type));
            out.writeDouble(body.mass);
            out.writeDouble(body.position.x);
            out.writeDouble(body.position.y);
            out.writeDouble(body.position.z);
            out.writeDouble(body.velocity.x);
            out.writeDouble(body.velocity.y);
            out.writeDouble(body.velocity.z);
            out.writeNullable(body.primary, (buffer, type) -> buffer.writeEnum(type));
        });
    }

    private static OrbitFrame read(RegistryFriendlyByteBuf buf) {
        return new OrbitFrame(buf.readList(in -> new Body(
                in.readNullable(buffer -> buffer.readEnum(Celestial.class)), in.readDouble(),
                new Vector3d(in.readDouble(), in.readDouble(), in.readDouble()),
                new Vector3d(in.readDouble(), in.readDouble(), in.readDouble()),
                in.readNullable(buffer -> buffer.readEnum(Celestial.class)))));
    }

    @Override
    public Type<OrbitFrame> type() {
        return TYPE;
    }
}
