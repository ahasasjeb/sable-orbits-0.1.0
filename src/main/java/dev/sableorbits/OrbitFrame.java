package dev.sableorbits;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;

/** Physics state for the debug overlay. A null type denotes a player-built rigid body. */
record OrbitFrame(boolean legacy, List<Body> bodies) implements CustomPacketPayload {
    private static final int MAX_STRUCTURES = 16;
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

    static OrbitFrame capture(ServerSubLevelContainer container, SolarSystem solar) {
        var pipeline = container.physicsSystem().getPipeline();
        List<Body> bodies = new ArrayList<>();
        var structures = new PriorityQueue<ServerSubLevel>(Comparator.comparingDouble(b -> b.getMassTracker().getMass()));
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
            bodies.add(new Body(type, mass, SableOrbits.center(body), pipeline.getLinearVelocity(body, new Vector3d())));
        }
        for (var body : structures) {
            bodies.add(new Body(null, body.getMassTracker().getMass(), SableOrbits.center(body),
                    pipeline.getLinearVelocity(body, new Vector3d())));
        }
        return new OrbitFrame(solar.legacy(), bodies);
    }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeBoolean(legacy);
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
        return new OrbitFrame(buf.readBoolean(), buf.readList(in -> new Body(
                in.readNullable(buffer -> buffer.readEnum(Celestial.class)), in.readDouble(),
                new Vector3d(in.readDouble(), in.readDouble(), in.readDouble()),
                new Vector3d(in.readFloat(), in.readFloat(), in.readFloat()))));
    }

    @Override
    public Type<OrbitFrame> type() {
        return TYPE;
    }
}
