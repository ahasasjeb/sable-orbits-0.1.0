package dev.sableorbits;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.OrbitMath.Elements;
import dev.sableorbits.OrbitMath.State;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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
    static final String SCALE = "v2/";
    private static final String ASTEROID_CATALOG = "sable_orbits:named_asteroids";
    static final String RING_ID = SCALE + "ice";
    static final String TROJAN_ID = SCALE + "trojan";
    private static final double RING_TILT = Math.toRadians(27);
    private static final int HEIGHT = 156;
    private final Map<UUID, Celestial> members = new LinkedHashMap<>();
    private final Map<UUID, Integration> integrated = new HashMap<>();
    private final Set<UUID> frozenViewers = new HashSet<>();
    private boolean legacy;
    private boolean catalogChecked;

    SolarSystem(ServerSubLevelContainer container) {
        container.getAllTickets().forEach((uuid, info) -> {
            for (var ticket : info.tickets()) {
                if (!ticket.type().equals(ORBIT)) continue;
                String key = (String) ticket.key();
                boolean unscaled = !key.startsWith(SCALE);
                legacy |= unscaled;
                String name = unscaled ? key : key.substring(SCALE.length());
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
        Celestial type = typeOf(body);
        return legacy && type != DIDYMOS ? null : type;
    }

    Celestial typeOf(ServerSubLevel body) {
        return members.get(body.getUniqueId());
    }

    boolean legacy() {
        return legacy;
    }

    private record Integration(Vector3d position, Vector3d velocity, Vector3d remainder) {}

    // In the outer system one gravity step can be smaller than a float velocity ULP.
    // Carry the lost fraction into the next world-space impulse.
    void carryImpulse(ServerSubLevel body, Vector3d impulse, double mass) {
        Integration state = integrated.get(body.getUniqueId());
        if (state == null) return;
        impulse.fma(mass, state.remainder);
        state.velocity.fma(1 / mass, impulse);
    }

    void correctRounding(ServerSubLevelContainer container, double dt) {
        var physics = container.physicsSystem();
        var pipeline = physics.getPipeline();
        Vector3d velocity = new Vector3d();
        for (UUID id : members.keySet()) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
            Pose3d pose = body.logicalPose();
            Vector3d position = pose.position();
            pipeline.getLinearVelocity(body, velocity);
            Integration state = integrated.get(id);
            if (state == null) {
                integrated.put(id, new Integration(new Vector3d(position), new Vector3d(velocity), new Vector3d()));
                continue;
            }
            state.velocity.sub(velocity, state.remainder);
            double velocityUlp = Math.ulp((float) velocity.get(velocity.maxComponent()));
            if (state.remainder.length() > 2 * velocityUlp) state.remainder.zero();
            state.velocity.set(velocity);
            Vector3d expected = state.position.fma(dt, velocity);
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
        return find(container, SUN);
    }

    ServerSubLevel find(ServerSubLevelContainer container, Celestial type) {
        for (var member : members.entrySet()) {
            if (member.getValue() == type && container.getSubLevel(member.getKey()) instanceof ServerSubLevel body
                    && !body.isRemoved()) {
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

    private record Orbit(Celestial type, Elements elements) {}

    void generate(ServerSubLevelContainer container) {
        if (exists()) {
            if (!catalogChecked) upgradeAsteroids(container);
            return;
        }
        List<Seed> system = new ArrayList<>();
        system.add(create(container, SUN));
        List<Orbit> orbits = new ArrayList<>();
        for (Celestial type : Celestial.values()) {
            if (type.primary == null && type.orbit != null) orbits.add(new Orbit(type, type.orbit));
        }
        for (int i = 0; i < 10; i++) {
            double au = 2.15 + (7 * i % 10) * 0.115;
            orbits.add(new Orbit(ASTEROID, Elements.solar(au, 0.035 + 0.011 * i,
                    1 + i % 5, 36 * i + 10, 113 * i, 47 * i)));
        }
        for (int i = 0; i < 6; i++) {
            orbits.add(new Orbit(KUIPER, Elements.solar(41 + i * 1.87, 0.04 + 0.018 * i,
                    2 + i, 60 * i + 29, 83 * i, 107 * i)));
        }
        orbits.sort(Comparator.comparingDouble(orbit -> orbit.elements.axis()));

        // Start each outer family around the barycenter of the bodies interior to it.
        double innerMass = system.getFirst().mass();
        for (Orbit orbit : orbits) {
            State state = addFamily(container, system, orbit, innerMass);
            if (orbit.type == EARTH) {
                addTrojans(container, system, state, Lagrange.L4, -3, 3);
            } else if (orbit.type == JUPITER) {
                addTrojans(container, system, state, Lagrange.L4, -4, -0.8, 3);
                addTrojans(container, system, state, Lagrange.L5, -3, 0.8, 4);
            }
            innerMass = recenter(system);
        }
        place(container, system, new Vector3d(0, HEIGHT, 0), new Vector3d());
        markCatalog(system.getFirst().body);
    }

    private State addFamily(ServerSubLevelContainer container, List<Seed> system, Orbit orbit, double innerMass) {
        List<Seed> family = family(container, orbit.type);
        double mass = recenter(family);
        double axis = orbit.elements.axis();
        double speed = OrbitMath.circularRelativeSpeed(axis * axis, innerMass, mass, OrbitMath.SOLAR_G);
        State state = orbit.elements.initial(speed);
        for (Seed seed : family) {
            seed.position.add(state.position());
            seed.velocity.add(state.velocity());
        }
        system.addAll(family);
        return state;
    }

    // Store the one-time generation marker with the Sun, since the asteroids
    // themselves are mineable and may be completely gone on a later load.
    private void markCatalog(ServerSubLevel sun) {
        if (sun.getUserDataTag() == null) sun.setUserDataTag(new CompoundTag());
        sun.getUserDataTag().putBoolean(ASTEROID_CATALOG, true);
        catalogChecked = true;
    }

    private void upgradeAsteroids(ServerSubLevelContainer container) {
        ServerSubLevel sun = sun(container);
        if (sun == null) return;
        if (sun.getUserDataTag() != null && sun.getUserDataTag().getBoolean(ASTEROID_CATALOG)) {
            catalogChecked = true;
            return;
        }
        // Only place the new families, using the existing Sun's position and drift.
        List<Seed> additions = new ArrayList<>();
        for (Celestial type : Celestial.values()) {
            if (!type.namedAsteroid() || type.primary != null || members.containsValue(type)) continue;
            addFamily(container, additions, new Orbit(type, type.orbit), sun.getMassTracker().getMass());
        }
        var pipeline = container.physicsSystem().getPipeline();
        place(container, additions, SableOrbits.center(sun), pipeline.getLinearVelocity(sun, new Vector3d()));
        markCatalog(sun);
    }

    private static void place(ServerSubLevelContainer container, List<Seed> system, Vector3d origin, Vector3d drift) {
        var pipeline = container.physicsSystem().getPipeline();
        for (Seed seed : system) {
            ServerSubLevel body = seed.body;
            Pose3d pose = body.logicalPose();
            pose.position().set(seed.position).add(origin);
            pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
            pose.orientation().set(seed.rotation);
            pipeline.teleport(body, pose.position(), pose.orientation());
            pipeline.addLinearAndAngularVelocity(body, seed.velocity.add(drift), seed.spin);
            body.updateLastPose();
            body.updateBoundingBox();
            body.forceUpdateGlobalBounds();
        }
    }

    private void addTrojans(ServerSubLevelContainer container, List<Seed> system, State orbit,
                            Lagrange point, double... offsets) {
        for (double offset : offsets) {
            State state = orbit.rotated(point.angle + Math.toRadians(offset));
            Seed rock = create(container, TROJAN);
            rock.position.set(state.position());
            rock.velocity.set(state.velocity());
            system.add(rock);
        }
    }

    private List<Seed> family(ServerSubLevelContainer container, Celestial type) {
        List<Seed> family = new ArrayList<>();
        Seed planet = create(container, type);
        family.add(planet);
        if (type.namedAsteroid()) {
            double spinPeriod = switch (type) {
                case DIDYMOS -> 180;
                case BENNU -> -340;
                case ARROKOTH -> 1280;
                default -> 420;
            };
            planet.spin.set(0, -Math.TAU / spinPeriod, 0);
        }
        if (type == SATURN) {
            planet.rotation.rotateX(RING_TILT);
            addRing(container, family, 12, 24.5, 0);
            addRing(container, family, 16, 32.5, 0.21);
        }
        for (Celestial moon : Celestial.values()) {
            if (moon.primary != type) continue;
            Seed satellite = create(container, moon);
            orbit(satellite, planet, moon.orbit, type);
            family.add(satellite);
        }
        return family;
    }

    private void addRing(ServerSubLevelContainer container, List<Seed> family, int count, double radius, double start) {
        for (int i = 0; i < count; i++) {
            Seed ice = create(container, ICE);
            Elements orbit = new Elements(radius, 0, RING_TILT, start + i * Math.TAU / count, 0, 0);
            orbit(ice, family.getFirst(), orbit, SATURN);
            family.add(ice);
        }
    }

    private static void orbit(Seed seed, Seed planet, Elements orbit, Celestial host) {
        double radius = orbit.axis();
        double gravity = OrbitMath.SOLAR_G + host.localGravity(radius * radius);
        double speed = OrbitMath.circularRelativeSpeed(radius * radius, planet.mass(), seed.mass(), gravity);
        State state = orbit.initial(speed);
        seed.position.set(state.position());
        seed.velocity.set(state.velocity());
        // JOML 1.10.5's rotationX writes the cosine into z. Compose from identity instead.
        seed.rotation.rotateX(orbit.tilt()).rotateY(-orbit.longitude());
        seed.spin.set(0, -speed / radius, 0).rotateX(orbit.tilt());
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
        if (type.fragment() || type.namedAsteroid()) {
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
