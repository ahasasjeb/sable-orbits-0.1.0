package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import lvjia.nadir.Nadir;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.satellite.Satellite;
import lvjia.nadir.satellite.Sight;
import lvjia.nadir.satellite.UserSatellites;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static lvjia.nadir.Nadir.ORBIT;
import static lvjia.nadir.universe.Celestial.*;

public final class SolarSystem {
    private static final double WAKE_DISTANCE = 48 * 48;
    private static final double SLEEP_DISTANCE = 72 * 72;
    private final Map<UUID, Celestial> members = new LinkedHashMap<>();
    private final Map<Celestial, UUID> named = new EnumMap<>(Celestial.class);
    private final Map<UUID, SystemSnapshot> frozenViewers = new HashMap<>();
    private final BeltData belt;
    // One ordered snapshot of the active bodies per sensor sweep. Never cache
    // dormant belt contacts here: they are sampled directly from BeltData.
    private final Map<UUID, Contact> contacts = new LinkedHashMap<>();
    private final Map<UUID, Contact> readings = Collections.unmodifiableMap(contacts);
    public OrbitDemo demo;
    public final Satellite flight;
    public final UserSatellites users;
    public final Sight sight = new Sight();

    public Satellite computer(UUID id) {
        return id.equals(flight.id()) ? flight : users.craft.get(id);
    }

    public Map<UUID, Contact> readings() {
        return readings;
    }

    public void updateFlights(ServerSubLevelContainer container) {
        contacts.clear();
        if (!hasSatellites()) return;
        var pipeline = container.physicsSystem().getPipeline();
        for (var body : container.getAllSubLevels()) {
            var other = contact(body, pipeline);
            if (other != null) contacts.put(other.id(), other);
        }
        sight.sample(this, container);
        if (flight.id() != null) flight.update(this, container);
        for (Satellite craft : users.craft.values()) craft.update(this, container);
    }

    public SolarSystem(ServerSubLevelContainer container) {
        belt = BeltData.get(container.getLevel());
        flight = Satellite.get(container.getLevel());
        users = UserSatellites.get(container.getLevel());
        // The physical body may also disappear via Sable's own removal path, without breaking the kit.
        // A normal UNLOADED plot does not invalidate a photograph taken before it unloaded.
        container.addObserver(new SubLevelObserver() {
            @Override public void onSubLevelRemoved(SubLevel body, SubLevelRemovalReason reason) {
                if (reason == SubLevelRemovalReason.REMOVED) {
                    var satellite = computer(body.getUniqueId());
                    if (satellite != null) satellite.discardCamera();
                }
            }
        });
        container.getAllTickets().forEach((uuid, info) -> {
            for (var ticket : info.tickets()) {
                if (!ticket.type().equals(ORBIT)) continue;
                String name = (String) ticket.key();
                Celestial type = Celestial.byId(name);
                track(uuid, type);
                if (belt.dormant.remove(uuid) != null) belt.setDirty();
            }
        });
    }

    public SystemScale scale() {
        return belt.scale;
    }

    // Sable may query material inertia while restoring plots, before the first level tick.
    public static SystemScale savedScale(ServerLevel level) {
        return BeltData.get(level).scale;
    }

    public int side(Celestial type, ServerSubLevel body) {
        return type == WATER ? WaterPlanet.side(body) : type == null ? 0 : scale().side(type);
    }

    public boolean hasSatellites() {
        return flight.id() != null || !users.craft.isEmpty();
    }

    public boolean exists() {
        return !members.isEmpty();
    }

    public void syncFrozen(ServerLevel level, ServerSubLevelContainer container, int serverTick) {
        frozenViewers.keySet().removeIf(id -> level.getPlayerByUUID(id) == null);
        SystemSnapshot frame = null;
        for (var player : level.players()) {
            if (serverTick % 4 != 0 && frozenViewers.containsKey(player.getUUID())) continue;
            if (frame == null) frame = snapshot(container);
            SystemSnapshot nearby = frame.near(player.position(), dormant());
            if (!nearby.equals(frozenViewers.put(player.getUUID(), nearby))) {
                PacketDistributor.sendToPlayer(player, nearby);
            }
        }
    }

    public void resume() {
        frozenViewers.clear();
    }

    public Celestial typeOf(ServerSubLevel body) {
        return users.craft.containsKey(body.getUniqueId()) ? SATELLITE : members.get(body.getUniqueId());
    }

    public Collection<BeltData.Rock> dormant() {
        return belt.dormant.values();
    }

    public boolean dormantMayApproach(Vector3d position, Vector3d velocity, double safeDistance, double seconds) {
        return belt.mayApproach(position, velocity, safeDistance, seconds);
    }

    void carryImpulse(ServerSubLevel body, Vector3d impulse, double mass, PhysicsPipeline pipeline) {
        var plot = (OrbitPrecision.Plot) body.getPlot();
        var state = plot.sableOrbits$motion();
        if (state == null) {
            if (typeOf(body) == null) return;
            state = new OrbitPrecision(body.logicalPose().position(), pipeline.getLinearVelocity(body, new Vector3d()));
            plot.sableOrbits$motion(state);
        }
        state.kick(impulse, mass);
    }

    public void correctRounding(ServerSubLevelContainer container, double dt) {
        var physics = container.physicsSystem();
        var pipeline = physics.getPipeline();
        Vector3d velocity = new Vector3d();
        for (var body : container.getAllSubLevels()) {
            if (body.isRemoved() || body.getMassTracker().isInvalid()) continue;
            var state = ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion();
            if (state == null) continue;
            Pose3d pose = body.logicalPose();
            pipeline.getLinearVelocity(body, velocity);
            if (state.finish(pose.position(), velocity, dt, physics.getConfig().solverIterations)) {
                Vector3d p = state.position;
                pipeline.teleport(body, new Vector3d((float) p.x, (float) p.y, (float) p.z), pose.orientation());
            }
        }
    }

    public ServerSubLevel sun(ServerSubLevelContainer container) {
        return find(container, SUN);
    }

    public ServerSubLevel find(ServerSubLevelContainer container, Celestial type) {
        if (!type.fragment()) {
            UUID id = named.get(type);
            return id != null && container.getSubLevel(id) instanceof ServerSubLevel body && !body.isRemoved()
                    ? body : null;
        }
        for (var member : members.entrySet()) {
            if (member.getValue() == type && container.getSubLevel(member.getKey()) instanceof ServerSubLevel body
                    && !body.isRemoved()) {
                return body;
            }
        }
        return null;
    }

    public void generate(ServerSubLevelContainer container) {
        if (exists()) return;
        belt.startNewSystem();
        new SystemGenerator(this).generate(container, belt);
    }

    public record Target(UUID id, Celestial type, int minimum) {}

    // Only enumerate and sort the two belts when a player actually opens a menu.
    public List<Target> targets(ServerSubLevelContainer container) {
        List<Target> targets = new ArrayList<>();
        members.forEach((id, type) -> {
            if (type == SATELLITE || !(container.getSubLevel(id) instanceof ServerSubLevel body)
                    || body.isRemoved() || body.getMassTracker().isInvalid()) return;
            int side = side(type, body);
            int minimum = side > 0 ? (int) Math.ceil(Math.sqrt(3) * side / 2) + 3 : type.fragment() ? 6 : 10;
            targets.add(new Target(id, type, minimum));
        });
        for (var rock : dormant()) targets.add(new Target(rock.id(), rock.type(), 6));
        targets.sort(Comparator.comparing((Target t) -> t.type.fragment())
                .thenComparing(Target::type).thenComparing(Target::id));
        return targets;
    }

    public record Contact(UUID id, String type, Vector3d center, Vector3d velocity, double mass, double radius) {}

    public Contact contact(ServerSubLevelContainer container, UUID id) {
        if (id == null) return null;
        BeltData.Rock rock = belt.dormant.get(id);
        if (rock != null) return new Contact(id, rock.type().id(), rock.position(), rock.velocity(),
                Long.bitCount(rock.pieces()) * 0.005, 2.5);
        if (!(container.getSubLevel(id) instanceof ServerSubLevel body)) return null;
        return contact(body, container.physicsSystem().getPipeline());
    }

    /** Geometry reference known to the simulated navigation sensors, not inferred from a photograph. */
    public Vector3d opticalCenter(ServerSubLevelContainer container, Contact contact) {
        var rock = belt.dormant.get(contact.id());
        if (rock != null) return rock.anchor(new Vector3d());
        if (container.getSubLevel(contact.id()) instanceof ServerSubLevel body && !body.isRemoved()) {
            var type = typeOf(body);
            if (type != null) {
                int side = side(type, body);
                return Celestial.center(body, body.logicalPose(), Math.max(1, side));
            }
        }
        return new Vector3d(contact.center());
    }

    private Contact contact(ServerSubLevel body, PhysicsPipeline pipeline) {
        if (body.isRemoved() || body.getMassTracker().isInvalid()) return null;
        Celestial type = typeOf(body);
        int side = side(type, body);
        var center = Nadir.center(body);
        var box = body.boundingBox();
        double r = side > 0 ? side * Math.sqrt(3) / 2 : Math.sqrt(Vector3d.lengthSquared(
                Math.max(center.x - box.minX(), box.maxX() - center.x),
                Math.max(center.y - box.minY(), box.maxY() - center.y),
                Math.max(center.z - box.minZ(), box.maxZ() - center.z)));
        var velocity = pipeline.getLinearVelocity(body, new Vector3d());
        var mass = body.getMassTracker().getMass();
        if (!center.isFinite() || !velocity.isFinite() || !Double.isFinite(r) || !(mass > 0 && Double.isFinite(mass)))
            return null;
        return new Contact(body.getUniqueId(), type == null ? "ship" : type.id(), center, velocity, mass, r);
    }

    public boolean available(ServerSubLevelContainer container, Target target) {
        if (belt.dormant.containsKey(target.id)) return true;
        return members.get(target.id) == target.type && target.type != SATELLITE
                && container.getSubLevel(target.id) instanceof ServerSubLevel body
                && !body.isRemoved() && !body.getMassTracker().isInvalid();
    }

    void guide(ServerSubLevel body, Vector3d center, double mass, Vector3d impulse,
               PhysicsPipeline pipeline, double dt) {
        Satellite flight = computer(body.getUniqueId());
        if (flight == null) return;
        UUID id = flight.target();
        BeltData.Rock rock = belt.dormant.get(id);
        Celestial type = rock == null ? members.get(id) : rock.type();
        var container = SubLevelContainer.getContainer(body.getLevel());
        ServerSubLevel host = id != null && container.getSubLevel(id) instanceof ServerSubLevel b ? b : null;
        flight.correct(body, center, mass, impulse, host, type, rock, pipeline, dt, scale());
    }

    void register(ServerSubLevelContainer container, ServerSubLevel body, Celestial type) {
        body.setName(type.id());
        container.addForceLoadTicket(body, ORBIT, type.id());
        track(body.getUniqueId(), type);
    }

    private void track(UUID id, Celestial type) {
        members.put(id, type);
        if (!type.fragment()) named.put(type, id);
    }

    static void initializeMotion(ServerSubLevel body, PhysicsPipeline pipeline, Vector3d velocity, Vector3d spin) {
        var position = body.logicalPose().position();
        var motion = new OrbitPrecision(position, velocity);
        pipeline.addLinearAndAngularVelocity(body, velocity, spin);
        motion.finish(position, pipeline.getLinearVelocity(body, new Vector3d()), 0, 0);
        ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion(motion);
        body.updateLastPose();
        body.updateBoundingBox();
        body.forceUpdateGlobalBounds();
    }

    public void updateBelt(ServerSubLevelContainer container) {
        var level = container.getLevel();
        var pipeline = container.physicsSystem().getPipeline();
        var sun = sun(container);
        if (sun != null && !sun.getMassTracker().isInvalid()) belt.advance(level.getGameTime(), Nadir.center(sun), sun.getMassTracker().getMass());
        Vector3d anchor = new Vector3d();
        var craft = find(container, SATELLITE);
        Vector3d observer = craft == null || craft.getMassTracker().isInvalid() ? null : Nadir.center(craft);
        List<Vector3d> observers = new ArrayList<>();
        if (observer != null) observers.add(observer);
        for (var id : users.craft.keySet()) {
            if (container.getSubLevel(id) instanceof ServerSubLevel active && !active.isRemoved()
                    && !active.getMassTracker().isInvalid()) observers.add(Nadir.center(active));
        }
        var sleeping = belt.dormant.values().iterator();
        while ((!observers.isEmpty() || !level.players().isEmpty()) && sleeping.hasNext()) {
            BeltData.Rock rock = sleeping.next();
            rock.anchor(anchor);
            if (!nearby(level, observers, anchor, WAKE_DISTANCE)) continue;
            int free = container.getOccupancy().nextClearBit(0);
            int side = 1 << container.getLogSideLength();
            if (free >= side * side) break;
            Pose3d pose = new Pose3d();
            pose.position().set(rock.position());
            pose.orientation().set(rock.rotation());
            ServerSubLevel body = (ServerSubLevel) container.allocateSubLevel(rock.id(), free % side, free / side, pose);
            register(container, body, rock.type());
            SystemGenerator.buildFragment(body, Fragments.shape(rock.type(), rock.id()), rock.pieces());
            pose = body.logicalPose();
            pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
            pose.orientation().set(rock.rotation());
            Vector3d offset = Celestial.center(body, pose, 1).sub(pose.position());
            pose.position().set(anchor).sub(offset);
            pipeline.teleport(body, pose.position(), pose.orientation());
            initializeMotion(body, pipeline, rock.velocity(), rock.spin());
            sleeping.remove();
            belt.setDirty();
        }

        if (level.getServer().getTickCount() % 20 != 0) return;
        var awake = members.entrySet().iterator();
        while (awake.hasNext()) {
            var entry = awake.next();
            UUID id = entry.getKey();
            Celestial type = entry.getValue();
            if (!type.belt()) continue;
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()
                    || body.getMassTracker().isInvalid()) {
                awake.remove();
                continue;
            }
            Pose3d pose = body.logicalPose();
            Vector3d center = Celestial.center(body, pose, 1);
            if (nearby(level, observers, center, SLEEP_DISTANCE)) continue;
            var tickets = container.getAllTickets().get(id);
            if (tickets == null || tickets.tickets().size() > 1) continue;
            long pieces = FragmentPieces.mask(body, type);
            if (pieces == 0 || !canSleep(body, type, pieces)) continue;
            Vector3d position = Nadir.center(body);
            Vector3d offset = pose.orientation().transformInverse(center.sub(position));
            Vector3d velocity = pipeline.getLinearVelocity(body, new Vector3d());
            var motion = ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion();
            if (motion != null) {
                velocity.add(motion.remainder);
                position.add(new Vector3d(motion.position).sub(pose.position()));
            }
            Vector3d spin = pipeline.getAngularVelocity(body, new Vector3d());
            belt.putDormant(new BeltData.Rock(id, type, position, velocity, new Quaterniond(pose.orientation()),
                    spin, offset, pieces));
            belt.setDirty();
            awake.remove();
            container.removeForceLoadTicket(body, ORBIT, type.id());
            container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        }
    }

    private static boolean nearby(ServerLevel level, List<Vector3d> observers, Vector3d position, double distanceSquared) {
        for (int i = 0; i < observers.size(); i++)
            if (observers.get(i).distanceSquared(position) <= distanceSquared) return true;
        for (var player : level.players()) {
            if (position.distanceSquared(player.getX(), player.getY(), player.getZ()) <= distanceSquared) return true;
        }
        return false;
    }

    private static boolean canSleep(ServerSubLevel body, Celestial type, long pieces) {
        // A mask represents ordinary mining and restoring the original blocks.
        // Keep plots with other block states, entities or attached bodies in Sable storage.
        var plot = body.getPlot();
        var shape = Fragments.shape(type, body.getUniqueId());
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

    public SystemSnapshot snapshot(ServerSubLevelContainer container) {
        List<SystemSnapshot.Entry> entries = new ArrayList<>(members.size());
        members.forEach((id, type) -> {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel body) || body.isRemoved()) return;
            Pose3d pose = body.logicalPose();
            int side = side(type, body);
            long pieces = side == 0 ? FragmentPieces.mask(body, type) : 0;
            entries.add(new SystemSnapshot.Entry(id, type, Celestial.center(body, pose, Math.max(1, side)),
                    new Quaternionf(pose.orientation()), pieces, side, type == SATELLITE ? flight.jets() : 0, null));
        });
        users.craft.forEach((id, user) -> {
            if (container.getSubLevel(id) instanceof ServerSubLevel body && !body.isRemoved()) {
                var pose = body.logicalPose();
                entries.add(new SystemSnapshot.Entry(id, SATELLITE, Celestial.center(body, pose, 1),
                        new Quaternionf(pose.orientation()), 7, 0, user.jets(), user.panels()));
            }
        });
        return new SystemSnapshot(entries);
    }
}
