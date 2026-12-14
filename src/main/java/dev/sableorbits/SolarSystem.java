package dev.sableorbits;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.sableorbits.Celestial.*;
import static dev.sableorbits.SableOrbits.ORBIT;

final class SolarSystem {
    private static final String SCALE = "v2/";
    static final String RING_ID = SCALE + "ice";
    private static final double RING_TILT = Math.toRadians(27);
    private static final int HEIGHT = 156;
    private final Map<UUID, Celestial> members = new LinkedHashMap<>();
    private final Map<UUID, Vector3d> integrated = new HashMap<>();
    private final Set<UUID> frozenViewers = new HashSet<>();
    private boolean legacy;

    SolarSystem(ServerSubLevelContainer container) {
        container.getAllTickets().forEach((uuid, info) -> {
            for (var ticket : info.tickets()) {
                if (!ticket.type().equals(ORBIT)) continue;
                String key = (String) ticket.key();
                legacy = !key.startsWith(SCALE);
                String name = legacy ? key : key.substring(SCALE.length());
                members.put(uuid, Celestial.valueOf(name.toUpperCase(Locale.ROOT)));
            }
        });
    }

    boolean exists() {
        return !members.isEmpty();
    }

    void syncFrozen(ServerLevel level, ServerSubLevelContainer container) {
        // Game time stands still, so a modulo-based send would either miss the
        // final pose entirely or send it every tick. Include late arrivals once.
        frozenViewers.removeIf(id -> level.getPlayerByUUID(id) == null);
        SystemSnapshot frame = null;
        for (var player : level.players()) {
            if (!frozenViewers.add(player.getUUID())) continue;
            if (frame == null) frame = snapshot(container);
            PacketDistributor.sendToPlayer(player, frame);
        }
    }

    void resume() {
        frozenViewers.clear();
    }

    int side(Celestial type) {
        if (legacy) return type.legacySide;
        return type.fragment() ? 0 : type.side;
    }

    Celestial member(ServerSubLevel body) {
        return legacy ? null : members.get(body.getUniqueId());
    }

    // Rapier integrates many float substeps. Near Pluto a small velocity component
    // can round to zero at every iteration. Carry only the rounding error in doubles.
    void correctRounding(ServerSubLevelContainer container, double dt) {
        var physics = container.physicsSystem();
        var pipeline = physics.getPipeline();
        Vector3d velocity = new Vector3d();
        for (UUID id : members.keySet()) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
            Pose3d pose = body.logicalPose();
            Vector3d position = pose.position();
            Vector3d expected = integrated.get(id);
            if (expected == null) {
                integrated.put(id, new Vector3d(position));
                continue;
            }
            expected.fma(dt, pipeline.getLinearVelocity(body, velocity));
            double ulp = Math.ulp((float) position.get(position.maxComponent()));
            double error = expected.distance(position);
            if (error > ulp * (physics.getConfig().solverIterations + 2)) {
                // Keep contact corrections, edits and teleports from the physics engine.
                expected.set(position);
            } else if (error > Math.max(0.0001, ulp)) {
                Vector3d rounded = new Vector3d((float) expected.x, (float) expected.y, (float) expected.z);
                pipeline.teleport(body, rounded, pose.orientation());
            }
        }
    }

    ServerSubLevel sun(ServerSubLevelContainer container) {
        for (var member : members.entrySet()) {
            if (member.getValue() == SUN && container.getSubLevel(member.getKey()) instanceof ServerSubLevel body) {
                return body;
            }
        }
        return null;
    }

    private record Seed(ServerSubLevel body, Vector3d position, Vector3d velocity, Quaterniond rotation, Vector3d spin) {
        Seed(ServerSubLevel body) {
            this(body, new Vector3d(), new Vector3d(), new Quaterniond(), new Vector3d());
        }

        double mass() {
            return body.getMassTracker().getMass();
        }
    }

    private record Orbit(Celestial type, double radius, double phase, double tilt) {}

    void generate(ServerSubLevelContainer container) {
        if (exists()) return;
        List<Seed> system = new ArrayList<>();
        system.add(create(container, SUN));
        List<Orbit> orbits = new ArrayList<>();
        for (Celestial type : Celestial.values()) {
            if (type.primary == null && type.radius > 0) orbits.add(new Orbit(type, type.radius, type.phase, 0));
        }
        for (int i = 0; i < 10; i++) {
            double radius = (2.15 + (7 * i % 10) * 0.115) * AU;
            orbits.add(new Orbit(ASTEROID, radius, i * Math.TAU / 10 + 0.17, 0.025 * Math.sin(i)));
        }
        for (int i = 0; i < 6; i++) {
            orbits.add(new Orbit(KUIPER, (41 + i * 1.87) * AU, i * Math.TAU / 6 + 0.51, 0));
        }
        orbits.sort(Comparator.comparingDouble(Orbit::radius));

        // Start each outer family around the barycenter of the bodies interior to it.
        double innerMass = system.getFirst().mass();
        for (Orbit orbit : orbits) {
            List<Seed> family = family(container, orbit.type);
            double mass = recenter(family);
            double speed = OrbitMath.circularRelativeSpeed(orbit.radius * orbit.radius, innerMass, mass, OrbitMath.SOLAR_G);
            Vector3d position = radial(orbit.radius, orbit.phase, orbit.tilt);
            Vector3d velocity = tangent(speed, orbit.phase, orbit.tilt);
            for (Seed seed : family) {
                seed.position.add(position);
                seed.velocity.add(velocity);
            }
            system.addAll(family);
            innerMass = recenter(system);
        }
        var pipeline = container.physicsSystem().getPipeline();
        for (Seed seed : system) {
            ServerSubLevel body = seed.body;
            Pose3d pose = body.logicalPose();
            pose.position().set(seed.position).add(0, HEIGHT, 0);
            pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
            pose.orientation().set(seed.rotation);
            pipeline.teleport(body, pose.position(), pose.orientation());
            pipeline.addLinearAndAngularVelocity(body, seed.velocity, seed.spin);
            body.updateLastPose();
            body.updateBoundingBox();
            body.forceUpdateGlobalBounds();
        }
    }

    private List<Seed> family(ServerSubLevelContainer container, Celestial type) {
        List<Seed> family = new ArrayList<>();
        Seed planet = create(container, type);
        family.add(planet);
        if (type == SATURN) {
            planet.rotation.rotateX(RING_TILT);
            addRing(container, family, 12, 24.5, 0);
            addRing(container, family, 16, 32.5, 0.21);
        }
        for (Celestial moon : Celestial.values()) {
            if (moon.primary != type) continue;
            Seed satellite = create(container, moon);
            orbit(satellite, planet, moon.radius, moon.phase, moon.tilt, type);
            family.add(satellite);
        }
        return family;
    }

    private void addRing(ServerSubLevelContainer container, List<Seed> family, int count, double radius, double start) {
        for (int i = 0; i < count; i++) {
            Seed ice = create(container, ICE);
            orbit(ice, family.getFirst(), radius, start + i * Math.TAU / count, RING_TILT, SATURN);
            family.add(ice);
        }
    }

    private static void orbit(Seed seed, Seed planet, double radius, double phase, double tilt, Celestial host) {
        double gravity = OrbitMath.SOLAR_G + host.localGravity(radius * radius);
        double speed = OrbitMath.circularRelativeSpeed(radius * radius, planet.mass(), seed.mass(), gravity);
        seed.position.set(radial(radius, phase, tilt));
        seed.velocity.set(tangent(speed, phase, tilt));
        // JOML 1.10.5's rotationX writes the cosine into z. Compose from identity instead.
        seed.rotation.rotateX(tilt).rotateY(-phase);
        seed.spin.set(0, -speed / radius, 0).rotateX(tilt);
    }

    private static Vector3d radial(double radius, double phase, double tilt) {
        return new Vector3d(radius * Math.cos(phase), 0, radius * Math.sin(phase)).rotateX(tilt);
    }

    private static Vector3d tangent(double speed, double phase, double tilt) {
        return new Vector3d(-speed * Math.sin(phase), 0, speed * Math.cos(phase)).rotateX(tilt);
    }

    private static double recenter(List<Seed> seeds) {
        Vector3d center = new Vector3d();
        Vector3d momentum = new Vector3d();
        double mass = 0;
        for (Seed seed : seeds) {
            center.fma(seed.mass(), seed.position);
            momentum.fma(seed.mass(), seed.velocity);
            mass += seed.mass();
        }
        center.div(mass);
        momentum.div(mass);
        for (Seed seed : seeds) {
            seed.position.sub(center);
            seed.velocity.sub(momentum);
        }
        return mass;
    }

    private Seed create(ServerSubLevelContainer container, Celestial type) {
        Pose3d pose = new Pose3d();
        pose.position().set(0, HEIGHT, 0);
        ServerSubLevel body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        body.setName(type.id());
        container.addForceLoadTicket(body, ORBIT, SCALE + type.id());
        members.put(body.getUniqueId(), type);
        if (type.fragment()) {
            var plot = body.getPlot();
            plot.newEmptyChunk(plot.getCenterChunk());
            for (var piece : Fragments.shape(type, body.getUniqueId())) {
                BlockPos at = plot.getCenterBlock().offset(piece.offset());
                body.getLevel().setBlock(at, piece.block().defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        } else {
            buildSurface(body, type);
        }
        return new Seed(body);
    }

    private static void buildSurface(ServerSubLevel body, Celestial type) {
        var plot = body.getPlot();
        int half = type.side / 2;
        int span = type.side - 1;
        BlockPos low = plot.getCenterBlock().offset(-half, -half, -half);
        BlockPos high = low.offset(span, span, span);
        ChunkPos.rangeClosed(new ChunkPos(low), new ChunkPos(high)).forEach(plot::newEmptyChunk);
        Block block = switch (type) {
            case SUN -> SableOrbits.STAR_SHELL.get();
            case JUPITER, SATURN, URANUS, NEPTUNE -> SableOrbits.MANTLE.get();
            case MOON, PHOBOS, DEIMOS, IO, EUROPA, GANYMEDE, CALLISTO, TITAN, ENCELADUS,
                    TITANIA, OBERON, TRITON -> SableOrbits.DEBRIS.get();
            default -> SableOrbits.CRUST.get();
        };
        // A sealed shell keeps all six faces solid without simulating the interior of a gas giant.
        boolean shell = type.side >= 18;
        for (BlockPos at : BlockPos.betweenClosed(low, high)) {
            if (shell && at.getX() != low.getX() && at.getX() != high.getX()
                    && at.getY() != low.getY() && at.getY() != high.getY()
                    && at.getZ() != low.getZ() && at.getZ() != high.getZ()) continue;
            body.getLevel().setBlock(at, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    SystemSnapshot snapshot(ServerSubLevelContainer container) {
        List<SystemSnapshot.Entry> entries = new ArrayList<>(members.size());
        members.forEach((id, type) -> {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) return;
            Pose3d pose = body.logicalPose();
            int size = side(type);
            long pieces = 0;
            if (size == 0) {
                BlockPos anchor = body.getPlot().getCenterBlock();
                var shape = Fragments.shape(type, id);
                for (int i = 0; i < shape.size(); i++) {
                    var piece = shape.get(i);
                    if (body.getLevel().getBlockState(anchor.offset(piece.offset())).is(piece.block())) pieces |= 1L << i;
                }
            }
            entries.add(new SystemSnapshot.Entry(id, type, Celestial.center(body, pose, Math.max(1, size)),
                    new Quaternionf(pose.orientation()), size, pieces));
        });
        return new SystemSnapshot(entries);
    }
}
