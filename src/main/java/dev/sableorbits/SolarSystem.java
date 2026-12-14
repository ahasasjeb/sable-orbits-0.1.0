package dev.sableorbits;

import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.sableorbits.OrbitMath.Elements;
import dev.sableorbits.OrbitMath.State;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static dev.sableorbits.Celestial.*;
import static dev.sableorbits.SableOrbits.ORBIT;

final class SolarSystem {
    static final String TICKET_PREFIX = "v2/";
    static final String EXPANDED_PREFIX = "v3/";
    static final String RING_ID = TICKET_PREFIX + "ice";
    static final String TROJAN_ID = TICKET_PREFIX + "trojan";
    private static final double RING_TILT = Math.toRadians(27);
    private static final int HEIGHT = 156;
    private static final double WAKE_DISTANCE = 48 * 48;
    private static final double SLEEP_DISTANCE = 72 * 72;
    private final Map<UUID, Celestial> members = new LinkedHashMap<>();
    private final Set<UUID> expanded = new HashSet<>();
    private final Map<UUID, Integration> integrated = new HashMap<>();
    private final Map<UUID, SystemSnapshot> frozenViewers = new HashMap<>();
    private final BeltData belt;

    SolarSystem(ServerSubLevelContainer container) {
        belt = BeltData.get(container.getLevel());
        container.getAllTickets().forEach((uuid, info) -> {
            for (var ticket : info.tickets()) {
                if (!ticket.type().equals(ORBIT)) continue;
                String key = (String) ticket.key();
                if (key.startsWith(EXPANDED_PREFIX)) {
                    expanded.add(uuid);
                } else if (!key.startsWith(TICKET_PREFIX)) {
                    throw new IllegalArgumentException("Unsupported orbit ticket: " + key);
                }
                String name = key.substring(TICKET_PREFIX.length());
                members.put(uuid, Celestial.valueOf(name.toUpperCase(Locale.ROOT)));
                if (belt.dormant.remove(uuid) != null) belt.setDirty();
            }
        });
        int existing = belt.dormant.size() + (int) members.values().stream().filter(type -> type == ASTEROID).count();
        if (existing > belt.generated) {
            belt.generated = existing;
            belt.setDirty();
        }
    }

    boolean exists() {
        return !members.isEmpty();
    }

    void syncFrozen(ServerLevel level, ServerSubLevelContainer container, int serverTick) {
        frozenViewers.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        SystemSnapshot frame = null;
        for (var player : level.players()) {
            if (serverTick % 4 != 0 && frozenViewers.containsKey(player.getUUID())) continue;
            if (frame == null) frame = snapshot(container);
            SystemSnapshot nearby = frame.near(player.position());
            if (!nearby.equals(frozenViewers.put(player.getUUID(), nearby))) {
                PacketDistributor.sendToPlayer(player, nearby);
            }
        }
    }

    void resume() {
        frozenViewers.clear();
    }

    Celestial typeOf(ServerSubLevel body) {
        return members.get(body.getUniqueId());
    }

    Collection<BeltData.Rock> dormant() {
        return belt.dormant.values();
    }

    void markBeltDirty() {
        belt.setDirty();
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
        if (!exists()) generatePlanets(container);
        int count = SableOrbits.MAIN_BELT_SIZE.get();
        if (belt.generated >= count) return;
        ServerSubLevel sun = sun(container);
        if (sun == null) return;
        Vector3d center = SableOrbits.center(sun);
        var pipeline = container.physicsSystem().getPipeline();
        Vector3d velocity = pipeline.getLinearVelocity(sun, new Vector3d());
        for (int i = belt.generated; i < count; i++) {
            Random random = new Random(408719L + 1951L * i);
            // Low-discrepancy spacing keeps the annulus populated when increasing the target.
            double longitude = 360 * (i * 0.61803398875 % 1);
            double au = 2.15 + 1.1 * (i * 0.7548776662 % 1);
            Elements elements = Elements.solar(au, 0.03 + random.nextDouble() * 0.13,
                    1 + random.nextDouble() * 9, longitude, random.nextDouble() * 360, random.nextDouble() * 360);
            double speed = OrbitMath.circularRelativeSpeed(elements.axis() * elements.axis(),
                    sun.getMassTracker().getMass(), 0, OrbitMath.SOLAR_G);
            State state = elements.initial(speed);
            UUID raw = UUID.randomUUID();
            int variant = i * 137 % Fragments.VARIANTS;
            UUID id = new UUID(raw.getMostSignificantBits(), raw.getLeastSignificantBits()
                    ^ ((raw.hashCode() ^ variant) & (Fragments.VARIANTS - 1)));
            int size = Fragments.shape(ASTEROID, id, true).size();
            Quaterniond rotation = new Quaterniond().rotateXYZ(random.nextDouble() * Math.TAU,
                    random.nextDouble() * Math.TAU, random.nextDouble() * Math.TAU);
            Vector3d spin = new Vector3d(random.nextDouble() - 0.5, random.nextDouble() - 0.5,
                    random.nextDouble() - 0.5).mul(0.24);
            belt.dormant.put(id, new BeltData.Rock(id, state.position().add(center), state.velocity().add(velocity),
                    rotation, spin, new Vector3d(), Fragments.fullMask(size)));
        }
        belt.generated = count;
        belt.setDirty();
    }

    private void generatePlanets(ServerSubLevelContainer container) {
        List<Seed> system = new ArrayList<>();
        system.add(create(container, SUN));
        List<Orbit> orbits = new ArrayList<>();
        for (Celestial type : Celestial.values()) {
            if (type.primary == null && type.orbit != null) orbits.add(new Orbit(type, type.orbit));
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
        place(container, system);
    }

    private State addFamily(ServerSubLevelContainer container, List<Seed> system, Orbit orbit, double innerMass) {
        List<Seed> family = family(container, orbit.type);
        double mass = orbit.type.fragment() ? 0 : recenter(family);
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

    private static void place(ServerSubLevelContainer container, List<Seed> system) {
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

    private void orbit(Seed seed, Seed planet, Elements orbit, Celestial host) {
        double radius = orbit.axis();
        double gravity = OrbitMath.SOLAR_G + host.localGravity(radius * radius);
        double speed = OrbitMath.circularRelativeSpeed(radius * radius, planet.mass(),
                typeOf(seed.body).fragment() ? 0 : seed.mass(), gravity);
        State state = orbit.initial(speed);
        seed.position.set(state.position());
        seed.velocity.set(state.velocity());
        // JOML 1.10.5's rotationX writes the cosine into z. Compose from identity instead.
        seed.rotation.rotateX(orbit.tilt()).rotateY(-orbit.longitude());
        seed.spin.set(0, -speed / radius, 0).rotateX(orbit.tilt());
    }

    private double recenter(List<Seed> seeds) {
        Vector3d center = new Vector3d();
        Vector3d momentum = new Vector3d();
        double mass = 0;
        for (Seed seed : seeds) {
            if (typeOf(seed.body).fragment()) continue;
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
        register(container, body, type);
        if (type.side == 0) {
            var shape = Fragments.shape(type, body.getUniqueId(), type.fragment());
            buildFragment(body, shape, Fragments.fullMask(shape.size()));
        } else {
            buildSurface(body, type);
        }
        return new Seed(body);
    }

    private void register(ServerSubLevelContainer container, ServerSubLevel body, Celestial type) {
        body.setName(type.id());
        String prefix = type.fragment() ? EXPANDED_PREFIX : TICKET_PREFIX;
        container.addForceLoadTicket(body, ORBIT, prefix + type.id());
        members.put(body.getUniqueId(), type);
        if (type.fragment()) expanded.add(body.getUniqueId());
    }

    private static void buildFragment(ServerSubLevel body, List<Fragments.Piece> shape, long pieces) {
        var plot = body.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        for (int i = 0; i < shape.size(); i++) {
            if ((pieces & 1L << i) == 0) continue;
            var piece = shape.get(i);
            BlockPos at = plot.getCenterBlock().offset(piece.offset());
            body.getLevel().setBlock(at, piece.block().defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    void updateBelt(ServerSubLevelContainer container) {
        var level = container.getLevel();
        var pipeline = container.physicsSystem().getPipeline();
        Vector3d anchor = new Vector3d();
        var sleeping = belt.dormant.values().iterator();
        while (sleeping.hasNext()) {
            BeltData.Rock rock = sleeping.next();
            if (!playerWithin(level, rock.anchor(anchor), WAKE_DISTANCE)) continue;
            int free = container.getOccupancy().nextClearBit(0);
            int side = 1 << container.getLogSideLength();
            if (free >= side * side) break;
            Pose3d pose = new Pose3d();
            pose.position().set(rock.position());
            pose.orientation().set(rock.rotation());
            ServerSubLevel body = (ServerSubLevel) container.allocateSubLevel(rock.id(), free % side, free / side, pose);
            register(container, body, ASTEROID);
            buildFragment(body, Fragments.shape(ASTEROID, rock.id(), true), rock.pieces());
            pose = body.logicalPose();
            pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
            pose.orientation().set(rock.rotation());
            Vector3d offset = Celestial.center(body, pose, 1).sub(pose.position());
            pose.position().set(anchor).sub(offset);
            pipeline.teleport(body, pose.position(), pose.orientation());
            pipeline.addLinearAndAngularVelocity(body, rock.velocity(), rock.spin());
            body.updateLastPose();
            body.updateBoundingBox();
            body.forceUpdateGlobalBounds();
            sleeping.remove();
            belt.setDirty();
        }

        if (level.getServer().getTickCount() % 20 != 0) return;
        var awake = members.entrySet().iterator();
        while (awake.hasNext()) {
            var entry = awake.next();
            UUID id = entry.getKey();
            if (entry.getValue() != ASTEROID || !expanded.contains(id)) continue;
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()
                    || body.getMassTracker().isInvalid()) {
                expanded.remove(id);
                integrated.remove(id);
                awake.remove();
                continue;
            }
            Pose3d pose = body.logicalPose();
            Vector3d center = Celestial.center(body, pose, 1);
            if (playerWithin(level, center, SLEEP_DISTANCE)) continue;
            if (container.getAllTickets().get(id).tickets().size() > 1) continue;
            long pieces = FragmentPieces.mask(body, ASTEROID, true);
            if (pieces == 0 || !canSleep(body, pieces)) continue;
            Vector3d position = SableOrbits.center(body);
            Vector3d offset = pose.orientation().transformInverse(center.sub(position));
            Vector3d velocity = pipeline.getLinearVelocity(body, new Vector3d());
            Integration state = integrated.remove(id);
            if (state != null) velocity.add(state.remainder);
            Vector3d spin = pipeline.getAngularVelocity(body, new Vector3d());
            belt.dormant.put(id, new BeltData.Rock(id, position, velocity, new Quaterniond(pose.orientation()),
                    spin, offset, pieces));
            belt.setDirty();
            expanded.remove(id);
            awake.remove();
            container.removeForceLoadTicket(body, ORBIT, EXPANDED_PREFIX + ASTEROID.id());
            container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        }
    }

    private static boolean playerWithin(ServerLevel level, Vector3d position, double distanceSquared) {
        for (var player : level.players()) {
            if (position.distanceSquared(player.getX(), player.getY(), player.getZ()) <= distanceSquared) return true;
        }
        return false;
    }

    private static boolean canSleep(ServerSubLevel body, long pieces) {
        // A mask represents ordinary mining and restoring the original blocks.
        // Keep plots with other block states, entities or attached bodies in Sable storage.
        var plot = body.getPlot();
        var shape = Fragments.shape(ASTEROID, body.getUniqueId(), true);
        BlockPos anchor = plot.getCenterBlock();
        int[] blocks = {0};
        for (var holder : plot.getLoadedChunks()) {
            var chunk = holder.getChunk();
            for (var section : chunk.getSections()) {
                if (!section.hasOnlyAir()) section.getStates().count((state, count) -> {
                    if (!state.isAir()) blocks[0] += count;
                });
            }
            ChunkPos pos = chunk.getPos();
            var bounds = new AABB(pos.getMinBlockX(), body.getLevel().getMinBuildHeight(), pos.getMinBlockZ(),
                    pos.getMaxBlockX() + 1, body.getLevel().getMaxBuildHeight(), pos.getMaxBlockZ() + 1);
            if (!body.getLevel().getEntities(null, bounds).isEmpty()) return false;
        }
        if (blocks[0] != Long.bitCount(pieces)) return false;
        for (int i = 0; i < shape.size(); i++) {
            if ((pieces & 1L << i) == 0) continue;
            var piece = shape.get(i);
            if (body.getLevel().getBlockState(anchor.offset(piece.offset())) != piece.block().defaultBlockState()) return false;
        }
        return SubLevelHelper.getLoadingDependencyChain(body).size() == 1
                && SubLevelHelper.getConnectedChain(body).size() == 1;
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
            boolean detailedShape = expanded.contains(id);
            long pieces = type.side == 0 ? FragmentPieces.mask(body, type, detailedShape) : 0;
            entries.add(new SystemSnapshot.Entry(id, type, Celestial.center(body, pose, Math.max(1, type.side)),
                    new Quaternionf(pose.orientation()), pieces, detailedShape));
        });
        for (var rock : dormant()) {
            entries.add(new SystemSnapshot.Entry(rock.id(), ASTEROID, rock.anchor(new Vector3d()),
                    new Quaternionf(rock.rotation()), rock.pieces(), true));
        }
        return new SystemSnapshot(entries);
    }
}
