package dev.sableorbits;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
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
record OrbitFrame(List<Body> bodies) implements CustomPacketPayload {
    private static final int MAX_STRUCTURES = 16;
    private static final int MAX_FRAGMENTS = 12;
    private static final double FRAGMENT_RANGE_SQUARED = 256 * 256;
    static final Type<OrbitFrame> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "orbit_frame"));
    static final StreamCodec<RegistryFriendlyByteBuf, OrbitFrame> CODEC =
            StreamCodec.ofMember(OrbitFrame::write, OrbitFrame::read);
    static Consumer<OrbitFrame> clientHandler = frame -> {};

    record Request() implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "request_orbits"));
        static final Request INSTANCE = new Request();

        @Override
        public Type<Request> type() {
            return TYPE;
        }
    }

    record Body(Celestial type, double mass, Vector3d position, Vector3d velocity) {}
    private record Nearby(double distance, Celestial type, Vector3d position, ServerSubLevel body, BeltData.Rock rock) {}

    static OrbitFrame capture(ServerSubLevelContainer container, SolarSystem solar, Vec3 viewer) {
        var pipeline = container.physicsSystem().getPipeline();
        List<Body> bodies = new ArrayList<>();
        var structures = new PriorityQueue<ServerSubLevel>(Comparator.comparingDouble(b -> b.getMassTracker().getMass()));
        var fragments = new PriorityQueue<Nearby>(Comparator.comparingDouble(Nearby::distance).reversed());
        for (var body : container.getAllSubLevels()) {
            if (body.isRemoved() || body.getMassTracker().isInvalid()) continue;
            double mass = body.getMassTracker().getMass();
            if (mass <= 0 || !Double.isFinite(mass)) continue;
            Celestial type = solar.typeOf(body);
            if (type == null) {
                structures.add(body);
                if (structures.size() > MAX_STRUCTURES) structures.remove();
                continue;
            }
            Vector3d position = SableOrbits.center(body);
            if (type.fragment()) {
                addNearby(fragments, viewer, type, position, body, null);
            } else {
                bodies.add(new Body(type, mass, position, pipeline.getLinearVelocity(body, new Vector3d())));
            }
        }
        for (var body : structures) {
            bodies.add(new Body(null, body.getMassTracker().getMass(), SableOrbits.center(body),
                    pipeline.getLinearVelocity(body, new Vector3d())));
        }
        for (var rock : solar.dormant()) {
            addNearby(fragments, viewer, rock.type(), rock.position(), null, rock);
        }
        for (Nearby fragment : fragments.stream().sorted(Comparator.comparingDouble(Nearby::distance)).toList()) {
            Vector3d velocity = fragment.body == null ? new Vector3d(fragment.rock.velocity())
                    : pipeline.getLinearVelocity(fragment.body, new Vector3d());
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
            out.writeFloat((float) body.velocity.x);
            out.writeFloat((float) body.velocity.y);
            out.writeFloat((float) body.velocity.z);
        });
    }

    private static OrbitFrame read(RegistryFriendlyByteBuf buf) {
        return new OrbitFrame(buf.readList(in -> new Body(
                in.readNullable(buffer -> buffer.readEnum(Celestial.class)), in.readDouble(),
                new Vector3d(in.readDouble(), in.readDouble(), in.readDouble()),
                new Vector3d(in.readFloat(), in.readFloat(), in.readFloat()))));
    }

    @Override
    public Type<OrbitFrame> type() {
        return TYPE;
    }
}
