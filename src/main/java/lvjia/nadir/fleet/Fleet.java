package lvjia.nadir.fleet;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Vector3d;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Discovery is deterministic. Once launched, Sable owns the entire ship and its contents. */
public final class Fleet extends SavedData {
    public static final String NUMBER = "sable_orbits_flight";
    private static final double DISCOVERY_DISTANCE = 112;
    private static final int CADENCE = 20;
    private record Ship(UUID id, Vector3d lastPosition) {}
    private record Port(Vector3d center, double radius) {}
    private boolean fixedFormation;
    private final boolean planetary;
    private final Map<Integer, Ship> launched = new HashMap<>();
    private final FleetRoute[] routes;
    private final int firstFormation;

    private Fleet(long seed, boolean planetary) {
        this.planetary = planetary;
        routes = FleetRoute.plan(seed);
        int leader = routes[routes.length - 1].formation();
        firstFormation = leader == 0 ? routes.length : leader - 1;
    }

    public static void register() {
        FleetComputer.register();
    }

    static Fleet get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(() -> new Fleet(level.getSeed(), PlanetaryWorld.isSurface(level)),
                (tag, provider) -> load(level.getSeed(), PlanetaryWorld.isSurface(level), tag), null), "sable_orbits_fleet");
    }

    static Fleet load(long seed, boolean planetary, CompoundTag tag) {
        var fleet = new Fleet(seed, planetary);
        var seeded = fleet.routes.clone();
        for (Tag entry : tag.getList("ships", Tag.TAG_COMPOUND)) {
            var data = (CompoundTag) entry;
            int number = data.getInt("number");
            if (number < 1 || number > fleet.routes.length || !data.hasUUID("id")) continue;
            Vector3d at = new Vector3d(data.getDouble("x"), data.getDouble("y"), data.getDouble("z"));
            if (!at.isFinite()) continue;
            fleet.launched.put(number, new Ship(data.getUUID("id"), at));
            // Legacy saves had only the seed. Their launched routes must retain that exact radius.
            var route = seeded[number - 1];
            double radius = data.contains("radius", Tag.TAG_DOUBLE) ? data.getDouble("radius") : route.radius();
            if (!(radius > 0 && Double.isFinite(radius))) radius = route.radius();
            fleet.lockRoute(route.withRadius(radius));
        }
        return fleet;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var list = new ListTag();
        launched.forEach((number, ship) -> {
            var data = new CompoundTag();
            data.putInt("number", number);
            data.putUUID("id", ship.id);
            data.putDouble("radius", routes[number - 1].radius());
            data.putDouble("x", ship.lastPosition.x);
            data.putDouble("y", ship.lastPosition.y);
            data.putDouble("z", ship.lastPosition.z);
            list.add(data);
        });
        tag.put("ships", list);
        return tag;
    }

    private void lockRoute(FleetRoute route) {
        routes[route.number() - 1] = route;
        if (route.formation() == 0) return;
        if (!fixedFormation) {
            fixedFormation = true;
            for (int i = firstFormation; i < routes.length; i++) routes[i] = routes[i].withRadius(route.radius());
        }
    }

    FleetRoute planned(int number, double hostRadius) {
        var route = routes[number - 1];
        if (!planetary || launched.containsKey(number) || route.formation() != 0 && fixedFormation) return route;
        return FleetLanes.clear(route, hostRadius);
    }

    private static double physicalRadius(ServerSubLevel body, double fallback) {
        return HullEnvelope.radius(body.getPlot().getBoundingBox(), body.getMassTracker().getCenterOfMass(), fallback);
    }

    FleetRoute route(ServerSubLevel body) {
        if (body.getUserDataTag() == null) return null;
        int number = body.getUserDataTag().getInt(NUMBER);
        Ship ship = launched.get(number);
        if (number < 1 || number > routes.length || ship == null || !ship.id.equals(body.getUniqueId())) return null;
        return routes[number - 1];
    }

    public static void tick(ServerLevel level, ServerSubLevelContainer container, SolarSystem solar) {
        long tick = level.getGameTime();
        if (tick % 4 != 0 || !Nadir.COMPUTERS) return;
        var fleet = get(level);
        // A last fix lets /fleet find a parked ship without keeping its plot and computer loaded.
        if (tick % CADENCE == 0) {
            for (var ship : fleet.launched.values()) {
                if (!(container.getSubLevel(ship.id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
                var p = Nadir.center(body);
                if (p.isFinite() && p.distanceSquared(ship.lastPosition) >= 1) {
                    ship.lastPosition.set(p);
                    fleet.setDirty();
                }
            }
        }
        if (level.players().isEmpty() || fleet.launched.size() >= fleet.routes.length) return;
        // Between full scans only a formation can spawn. Its routes are contiguous at the end.
        int first = tick % CADENCE == 0 ? 0 : fleet.firstFormation;
        if (first == fleet.routes.length) return;
        var centers = new EnumMap<Celestial, Port>(Celestial.class);
        for (int index = first; index < fleet.routes.length; index++) {
            var route = fleet.routes[index];
            if (fleet.launched.containsKey(route.number())) continue;
            Port port = centers.computeIfAbsent(route.primary(), type -> {
                var host = solar.find(container, type);
                if (host == null || host.getMassTracker().isInvalid()) return null;
                double radius = fleet.planetary ? physicalRadius(host, FleetLanes.bodyRadius(type)) : 0;
                return new Port(Nadir.center(host), radius);
            });
            if (port == null) continue;
            route = fleet.planned(route.number(), port.radius);
            var p = route.offset(tick).add(port.center);
            double reach = route.formation() == 0 ? DISCOVERY_DISTANCE : DISCOVERY_DISTANCE + 60;
            for (var player : level.players()) {
                if (!PlanetaryWorld.inOrbit(player) || p.distanceSquared(player.getX(),
                        player.getY() + OrbitalSpace.offset(player), player.getZ()) > reach * reach) continue;
                if (launch(level, container, solar, route.number()) != null) return;
                break; // An occupied lane is blocked for every player this tick.
            }
        }
    }

    static ServerSubLevel launch(ServerLevel level, ServerSubLevelContainer container, SolarSystem solar, int number) {
        if (!Nadir.COMPUTERS) return null;
        var fleet = get(level);
        if (number < 1 || number > fleet.routes.length) return null;
        var ship = fleet.launched.get(number);
        if (ship != null)
            return container.getSubLevel(ship.id) instanceof ServerSubLevel body && !body.isRemoved() ? body : null;
        var route = fleet.routes[number - 1];
        var host = solar.find(container, route.primary());
        if (host == null || host.getMassTracker().isInvalid()) return null;
        if (fleet.planetary) route = fleet.planned(number, physicalRadius(host, FleetLanes.bodyRadius(route.primary())));
        var start = route.offset(level.getGameTime()).add(Nadir.center(host));
        if (!start.isFinite()) return null;
        var local = OrbitalSpace.local(level, start);
        // If the patrol point is occupied, delay launch rather than overlap an existing build.
        for (var player : level.players()) {
            if (player.getBoundingBox().intersects(local.x - 12, local.y - 8, local.z - 12,
                    local.x + 12, local.y + 8, local.z + 12)) return null;
        }
        var query = new Vector3d();
        for (var other : container.getAllSubLevels()) {
            if (other.isRemoved()) continue;
            var box = other.boundingBox();
            // Retain the local physics overlap check and, for the planetary chart, also check the
            // candidate in the target's height band: neighboring global poses need not share a band.
            boolean localOverlap = intersectsLaunch(box, local);
            boolean chartOverlap = false;
            if (fleet.planetary) {
                OrbitalSpace.global(other, query.zero());
                query.negate().add(start);
                chartOverlap = intersectsLaunch(box, query);
            }
            if (!localOverlap && !chartOverlap) continue;
            // Rotated terrain can have very broad, empty AABB corners. Rule out overlap only when
            // the actual terrain hull cannot reach the original launch box (with extra block-shape margin).
            var type = fleet.planetary ? solar.typeOf(other) : null;
            if (type != null && type.coreMass > 0 && !other.getMassTracker().isInvalid()) {
                double radius = physicalRadius(other, Double.POSITIVE_INFINITY) + FleetLanes.LAUNCH_RADIUS + 2;
                var center = other.logicalPose().transformPosition(new Vector3d(other.getMassTracker().getCenterOfMass()));
                if ((!localOverlap || center.distanceSquared(local) > radius * radius)
                        && (!chartOverlap || center.distanceSquared(query) > radius * radius)) continue;
            }
            return null;
        }
        Pose3d pose = new Pose3d();
        pose.position().set(local);
        var body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        body.setName((route.formation() == 0 ? "Ship " : "Fleet ") + number);
        var data = new CompoundTag();
        data.putInt(NUMBER, number);
        body.setUserDataTag(data);
        fleet.launched.put(number, new Ship(body.getUniqueId(), start));
        fleet.lockRoute(route);
        fleet.setDirty();
        FleetHull.build(body, route);
        pose = body.logicalPose();
        pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
        pose.position().set(start);
        var physics = container.physicsSystem().getPipeline();
        var velocity = OrbitalSpace.velocity(host, physics, new Vector3d());
        if (route.formation() != 0) velocity.add(route.tangent(level.getGameTime()));
        SolarSystem.initializeMotion(body, physics, velocity, new Vector3d());
        FleetHull.board(body, route);
        FleetComputer.boot(body, route);
        return body;
    }

    private static boolean intersectsLaunch(BoundingBox3dc box, Vector3d point) {
        return box.intersects(point.x - 12, point.y - 8, point.z - 12,
                point.x + 12, point.y + 8, point.z + 12);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("fleet").requires(source -> Nadir.COMPUTERS)
                .executes(ctx -> view(ctx.getSource(), 0))
                .then(Commands.argument("number", IntegerArgumentType.integer(1, 100))
                        .executes(ctx -> view(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "number"))));
    }

    public static int view(CommandSourceStack source, int number) throws CommandSyntaxException {
        var level = PlanetaryWorld.orbit(source.getServer());
        if (level == null) return 0;
        Fleet fleet = get(level);
        if (number == 0 || number > fleet.routes.length) {
            int group = fleet.routes[fleet.routes.length - 1].formation();
            source.sendSuccess(() -> Component.translatable("fleet.list", fleet.routes.length, fleet.launched.size()), false);
            if (group != 0) source.sendSuccess(() -> Component.translatable("fleet.group", group, fleet.routes.length), false);
            return fleet.routes.length;
        }
        var player = source.getPlayerOrException();
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return 0;
        var solar = Nadir.system(level, container);
        solar.generate(container);
        var body = launch(level, container, solar, number);
        var ship = fleet.launched.get(number);
        if (ship == null) {
            source.sendFailure(Component.translatable("fleet.blocked"));
            return 0;
        }
        Vector3d p = body == null ? ship.lastPosition : Nadir.center(body);
        OrbitalSpace.teleport(player, level, p.x + 14, p.y + 7, p.z + 14, 135, 15);
        var route = fleet.routes[number - 1];
        var mission = Component.translatable("fleet." + route.mission().name().toLowerCase(java.util.Locale.ROOT));
        source.sendSuccess(() -> Component.translatable("fleet.ship", number, route.size().name(), mission,
                route.primary().id(), ship.id.toString(), body == null ? Component.translatable("fleet.last") : ""), false);
        return 1;
    }
}
