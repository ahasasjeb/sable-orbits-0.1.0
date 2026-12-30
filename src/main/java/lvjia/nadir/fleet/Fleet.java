package lvjia.nadir.fleet;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.universe.SystemScale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Vector3d;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Discovery is deterministic. Once launched, Sable owns the entire ship and its contents. */
public final class Fleet extends SavedData {
    static final String NUMBER = "sable_orbits_flight";
    private static final double DISCOVERY_DISTANCE = 112;
    private static final int CADENCE = 20;
    private record Ship(UUID id, Vector3d lastPosition) {}
    private final Map<Integer, Ship> launched = new HashMap<>();
    private final FleetRoute[] routes;
    private final int firstFormation;
    // Null only before a new fleet chart has seen a generated solar system (/fleet can be used early).
    private SystemScale chart;

    Fleet(long seed) {
        routes = FleetRoute.plan(seed);
        int leader = routes[routes.length - 1].formation();
        firstFormation = leader == 0 ? routes.length : leader - 1;
    }

    public static void register() {
        FleetComputer.register();
    }

    static Fleet get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(() -> new Fleet(level.getSeed()),
                (tag, provider) -> load(level.getSeed(), tag), null), "sable_orbits_fleet");
    }

    static Fleet load(long seed, CompoundTag tag) {
        var fleet = new Fleet(seed);
        if (!tag.contains("patrol_au", Tag.TAG_INT)) fleet.chooseChart(SystemScale.LEGACY);
        else if (tag.getInt("patrol_au") != 0)
            fleet.chooseChart(tag.getInt("patrol_au") == (int) SystemScale.EXPANDED.au()
                    ? SystemScale.EXPANDED : SystemScale.LEGACY);
        for (Tag entry : tag.getList("ships", Tag.TAG_COMPOUND)) {
            var data = (CompoundTag) entry;
            int number = data.getInt("number");
            if (number < 1 || number > fleet.routes.length || !data.hasUUID("id")) continue;
            Vector3d at = new Vector3d(data.getDouble("x"), data.getDouble("y"), data.getDouble("z"));
            if (at.isFinite()) fleet.launched.put(number, new Ship(data.getUUID("id"), at));
        }
        return fleet;
    }

    void chooseChart(SystemScale scale) {
        if (chart != null) return; // existing stock routes and player-edited onboard programs keep their chart
        chart = scale;
        if (scale == SystemScale.EXPANDED)
            for (int i = 0; i < routes.length; i++) routes[i] = routes[i].forLayout(scale);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("patrol_au", chart == null ? 0 : (int) chart.au());
        var list = new ListTag();
        launched.forEach((number, ship) -> {
            var data = new CompoundTag();
            data.putInt("number", number);
            data.putUUID("id", ship.id);
            data.putDouble("x", ship.lastPosition.x);
            data.putDouble("y", ship.lastPosition.y);
            data.putDouble("z", ship.lastPosition.z);
            list.add(data);
        });
        tag.put("ships", list);
        return tag;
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
        fleet.chooseChart(solar.scale()); // Nadir ticks fleets only after solar generation
        // A last fix lets /fleet find a parked ship without keeping its plot and computer loaded.
        if (tick % CADENCE == 0) {
            for (var ship : fleet.launched.values()) {
                if (!(container.getSubLevel(ship.id) instanceof ServerSubLevel body) || body.isRemoved()) continue;
                var p = body.logicalPose().position();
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
        var centers = new EnumMap<Celestial, Vector3d>(Celestial.class);
        for (int index = first; index < fleet.routes.length; index++) {
            var route = fleet.routes[index];
            if (fleet.launched.containsKey(route.number())) continue;
            Vector3d center = centers.computeIfAbsent(route.primary(), type -> {
                var host = solar.find(container, type);
                return host == null || host.getMassTracker().isInvalid() ? null : Nadir.center(host);
            });
            if (center == null) continue;
            var p = route.offset(tick).add(center);
            double reach = route.formation() == 0 ? DISCOVERY_DISTANCE : DISCOVERY_DISTANCE + 60;
            for (var player : level.players()) {
                if (p.distanceSquared(player.getX(), player.getY(), player.getZ()) > reach * reach) continue;
                if (launch(level, container, solar, route.number()) != null) return;
                break; // An occupied lane is blocked for every player this tick.
            }
        }
    }

    static ServerSubLevel launch(ServerLevel level, ServerSubLevelContainer container, SolarSystem solar, int number) {
        if (!Nadir.COMPUTERS) return null;
        var fleet = get(level);
        if (number < 1 || number > fleet.routes.length || !solar.exists()) return null;
        fleet.chooseChart(solar.scale());
        var ship = fleet.launched.get(number);
        if (ship != null)
            return container.getSubLevel(ship.id) instanceof ServerSubLevel body && !body.isRemoved() ? body : null;
        var route = fleet.routes[number - 1];
        var host = solar.find(container, route.primary());
        if (host == null || host.getMassTracker().isInvalid()) return null;
        var start = route.offset(level.getGameTime()).add(Nadir.center(host));
        if (!start.isFinite()) return null;
        // If the patrol point is occupied, delay launch rather than overlap an existing build.
        for (var player : level.players()) {
            if (player.getBoundingBox().intersects(start.x - 12, start.y - 8, start.z - 12,
                    start.x + 12, start.y + 8, start.z + 12)) return null;
        }
        for (var other : container.getAllSubLevels()) {
            if (other.isRemoved()) continue;
            var box = other.boundingBox();
            if (box.intersects(start.x - 12, start.y - 8, start.z - 12, start.x + 12, start.y + 8, start.z + 12))
                return null;
        }
        Pose3d pose = new Pose3d();
        pose.position().set(start);
        var body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        body.setName((route.formation() == 0 ? "Ship " : "Fleet ") + number);
        var data = new CompoundTag();
        data.putInt(NUMBER, number);
        body.setUserDataTag(data);
        fleet.launched.put(number, new Ship(body.getUniqueId(), start));
        fleet.setDirty();
        FleetHull.build(body, route);
        pose = body.logicalPose();
        pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
        pose.position().set(start);
        var physics = container.physicsSystem().getPipeline();
        physics.teleport(body, start, pose.orientation());
        var velocity = physics.getLinearVelocity(host, new Vector3d());
        if (route.formation() != 0) velocity.add(route.tangent(level.getGameTime()));
        physics.addLinearAndAngularVelocity(body, velocity, new Vector3d());
        body.updateLastPose();
        body.updateBoundingBox();
        body.forceUpdateGlobalBounds();
        FleetHull.board(body, route);
        FleetComputer.boot(body, route);
        return body;
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("fleet").requires(source -> Nadir.COMPUTERS)
                .executes(ctx -> view(ctx.getSource(), 0))
                .then(Commands.argument("number", IntegerArgumentType.integer(1, 100))
                        .executes(ctx -> view(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "number"))));
    }

    public static int view(CommandSourceStack source, int number) throws CommandSyntaxException {
        var level = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Nadir.SPACE));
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
        Vector3d p = body == null ? ship.lastPosition : body.logicalPose().position();
        player.teleportTo(level, p.x + 14, p.y + 7, p.z + 14, 135, 15);
        var route = fleet.routes[number - 1];
        var mission = Component.translatable("fleet." + route.mission().name().toLowerCase(java.util.Locale.ROOT));
        source.sendSuccess(() -> Component.translatable("fleet.ship", number, route.size().name(), mission,
                route.primary().id(), ship.id.toString(), body == null ? Component.translatable("fleet.last") : ""), false);
        return 1;
    }
}
