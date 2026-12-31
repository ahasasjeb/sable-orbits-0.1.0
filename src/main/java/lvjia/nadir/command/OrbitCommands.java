package lvjia.nadir.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.simibubi.create.content.fluids.pipes.FluidPipeBlockEntity;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.fleet.Fleet;
import lvjia.nadir.gravity.GravityGenerator;
import lvjia.nadir.satellite.LandingMission;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.Lagrange;
import lvjia.nadir.universe.OrbitDemo;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.universe.SunlightBlock;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.PlanetTravel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static lvjia.nadir.Nadir.center;
import static lvjia.nadir.Nadir.isSpace;
import static lvjia.nadir.Nadir.system;

public final class OrbitCommands {
    private static final int MAX_VOLUME = 4096;
    private final SubLevelLoadingTicketType<Unit> pin =
            SubLevelLoadingTicketType.create(ResourceLocation.fromNamespaceAndPath(Nadir.ID, "pin"), Unit.CODEC);
    public void register(RegisterCommandsEvent event) {
        var view = Commands.literal("view");
        var systemInfo = Commands.literal("system").executes(ctx -> showSystem(ctx.getSource()));
        var land = Commands.literal("land").requires(source -> PlanetaryWorld.isSurface(source.getServer().overworld()));
        var lagrange = Commands.literal("lagrange");
        for (Celestial type : Celestial.values()) {
            if (type.fragment()) continue;
            var body = Commands.literal(type.id()).executes(ctx -> viewBody(ctx.getSource(), type));
            systemInfo.then(Commands.literal(type.id()).executes(ctx -> showOrbit(ctx.getSource(), type)));
            if (type.side != 0) {
                var surface = Commands.literal(type.id()).executes(ctx -> land(ctx.getSource(), type, type == Celestial.EARTH ? Direction.UP : Direction.EAST));
                for (Direction face : Direction.values()) {
                    surface.then(Commands.literal(face.getName()).executes(ctx -> land(ctx.getSource(), type, face)));
                }
                land.then(surface);
            }
            if (type.primary == null && type != Celestial.SUN
                    && type != Celestial.SATELLITE && !type.namedAsteroid()) {
                lagrange.then(Commands.literal(type.id()).executes(ctx -> lagrange(ctx.getSource(), type, null)));
                for (Lagrange point : Lagrange.values()) {
                    body.then(Commands.literal(point.id()).executes(ctx -> lagrange(ctx.getSource(), type, point)));
                }
            }
            view.then(body);
        }
        event.getDispatcher().register(Commands.literal("sableorbit")
                .requires(source -> source.hasPermission(2))
                .then(Fleet.command())
                .then(view)
                .then(land)
                .then(Commands.literal("mission").requires(s -> PlanetaryWorld.isSurface(s.getServer().overworld()))
                        .executes(ctx -> mission(ctx.getSource(), false))
                        .then(Commands.literal("landing").executes(ctx -> mission(ctx.getSource(), true)))
                        .then(Commands.literal("status").executes(ctx -> mission(ctx.getSource(), false))))
                .then(lagrange)
                .then(Commands.literal("assemble")
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                        .executes(ctx -> assemble(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "from"),
                                                BlockPosArgument.getBlockPos(ctx, "to"))))))
                .then(Commands.literal("demo").executes(ctx -> demo(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(systemInfo)
                .then(Commands.literal("pin").then(Commands.argument("id", StringArgumentType.word())
                        .executes(ctx -> pin(ctx.getSource(), StringArgumentType.getString(ctx, "id"), true))))
                .then(Commands.literal("unpin").then(Commands.argument("id", StringArgumentType.word())
                        .executes(ctx -> pin(ctx.getSource(), StringArgumentType.getString(ctx, "id"), false))))
                .then(Commands.literal("velocity").then(Commands.argument("id", StringArgumentType.word())
                        .then(Commands.argument("vx", DoubleArgumentType.doubleArg(-100, 100))
                                .then(Commands.argument("vy", DoubleArgumentType.doubleArg(-100, 100))
                                        .then(Commands.argument("vz", DoubleArgumentType.doubleArg(-100, 100))
                                                .executes(ctx -> velocity(ctx.getSource(), StringArgumentType.getString(ctx, "id"),
                                                        new Vector3d(DoubleArgumentType.getDouble(ctx, "vx"),
                                                                DoubleArgumentType.getDouble(ctx, "vy"),
                                                                DoubleArgumentType.getDouble(ctx, "vz"))))))))));
    }

    private int mission(CommandSourceStack source, boolean start) {
        var level = source.getServer().overworld();
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return fail(source, "Solar system unavailable.");
        return LandingMission.command(source, container, system(level, container), start);
    }

    private int lagrange(CommandSourceStack source, Celestial type, Lagrange view) throws CommandSyntaxException {
        ServerLevel level = PlanetaryWorld.orbit(source.getServer());
        if (level == null) return fail(source, "Choose the Cubical Solar System world preset.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var sun = solar.sun(container);
        var planet = solar.find(container, type);
        if (sun == null || planet == null) return fail(source, "Sun or planet unavailable.");
        for (Lagrange point : Lagrange.values()) {
            if (view != null && point != view) continue;
            var state = point.locate(container.physicsSystem().getPipeline(), sun, planet);
            if (state == null) return fail(source, "No orbital plane for this pair.");
            Vector3d p = state.position();
            Vector3d v = state.velocity();
            say(source, String.format(Locale.ROOT, "sun/%s %s  %.2f %.2f %.2f  |  v %.6f %.6f %.6f blocks/s",
                    type.id(), point, p.x, p.y, p.z, v.x, v.y, v.z));
            if (view == null) continue;
            var player = source.getPlayerOrException();
            Vector3d radial = new Vector3d(p).sub(center(sun));
            double yaw = Math.atan2(radial.x, -radial.z);
            double distance = type == Celestial.JUPITER && point.angle != 0 ? 85 : 24;
            OrbitalSpace.teleport(player, level, p.x + distance * Math.sin(yaw), p.y + 12 - player.getEyeHeight(),
                    p.z - distance * Math.cos(yaw), (float) Math.toDegrees(yaw),
                    (float) Math.toDegrees(Math.atan2(12, distance)));
        }
        return 1;
    }

    public static int viewBody(CommandSourceStack source, Celestial type) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        ServerLevel level = PlanetaryWorld.orbit(source.getServer());
        if (level == null) return fail(source, "Choose the Cubical Solar System world preset.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var sun = solar.sun(container);
        for (var entry : solar.snapshot(container).entries()) {
            if (entry.type() != type) continue;
            Vector3d target = entry.center();
            double yaw = 0;
            if (type != Celestial.SUN && sun != null) {
                Vector3d light = Celestial.center(sun, sun.logicalPose()).sub(target);
                yaw = Math.atan2(light.x, -light.z) + Math.toRadians(25);
            }
            double distance = Math.max(1.5, entry.side() * (type == Celestial.SUN ? 2.4 : 3.5));
            if (PlanetaryWorld.isSurface(level)) distance = Math.min(245, distance);
            if (type == Celestial.SATELLITE) {
                distance = 5;
                yaw = Math.toRadians(24);
            } else if (type.namedAsteroid() && entry.vanilla()) {
                distance = type.diameter() * 3.5;
                // Look across the long axis to reveal the neck or the binary separation.
                Vector3f normal = entry.rotation().transformPositiveZ(new Vector3f());
                yaw = Math.atan2(normal.x, -normal.z) + Math.toRadians(12);
                if (type == Celestial.DIDYMOS) {
                    var moon = solar.find(container, Celestial.DIMORPHOS);
                    if (moon != null) {
                        Vector3d delta = center(moon).sub(target);
                        yaw = Math.atan2(delta.z, delta.x);
                        if (delta.length() < type.diameter() * 10) {
                            target.fma(0.5, delta);
                            distance += delta.length() * 0.5;
                        }
                    }
                }
            }
            double pitch = Math.toRadians(switch (type) {
                case SUN -> 13;
                case SATURN -> 58;
                case VESTA -> -48;
                case ARROKOTH, EROS -> 39;
                default -> 25;
            });
            // Keep the viewpoint in the body's height band so Sable streams
            // the actual plot even near a vertical rebase.
            if (PlanetaryWorld.isSurface(level) && OrbitalSpace.offset(target.y + distance * Math.sin(pitch)
                    - player.getEyeHeight()) != OrbitalSpace.offset(target.y)) pitch = -pitch;
            double horizontal = distance * Math.cos(pitch);
            OrbitalSpace.teleport(player, level, target.x + horizontal * Math.sin(yaw),
                    target.y + distance * Math.sin(pitch) - player.getEyeHeight(),
                    target.z - horizontal * Math.cos(yaw), (float) Math.toDegrees(yaw), (float) Math.toDegrees(pitch));
            return 1;
        }
        return fail(source, "Body unavailable: " + type.id());
    }

    private int land(CommandSourceStack source, Celestial type, Direction face) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!PlanetTravel.land(player, type, face)) return fail(source, "Body unavailable: " + type.id());
        return say(source, String.format(Locale.ROOT, "%s / %s   %d × %d   %.3f g",
                type.id(), face.getName(), type.width(), type.width(), type.surfaceGravityRatio()));
    }

    private int showOrbit(CommandSourceStack source, Celestial type) {
        var level = PlanetaryWorld.orbit(source.getServer());
        if (level == null) return fail(source, "Choose the Cubical Solar System world preset.");
        var container = SubLevelContainer.getContainer(level);
        var solar = system(level, container);
        solar.generate(container);
        var body = solar.find(container, type);
        if (body == null) return fail(source, "Body unavailable: " + type.id());
        double km = OrbitMath.KM_PER_BLOCK;
        if (type != Celestial.SATELLITE) {
            double escape = type.escapeSpeed(body.getMassTracker().getMass(), type.side / 2);
            say(source, String.format(Locale.ROOT, "%s   D %.3f km   g %.5f g   v_esc %.4f km/s   spin %.5f d   tilt %.3f°",
                    type.id(), type.diameter() * km, type.surfaceGravityRatio(), escape * km / OrbitMath.TIME_SCALE,
                    type.rotationDays(), type.obliquityDegrees()));
            if (type == Celestial.SUN) return 1;
            double axis = type.semiMajorAxisKm(), e = type.eccentricity();
            say(source, String.format(Locale.ROOT, "J2000   a %.3f km   e %.8f   i %.4f°   T %.5f d   %.3f … %.3f km",
                    axis, e, type.inclinationDegrees(), type.orbitalPeriodDays(), axis * (1 - e), axis * (1 + e)));
        } else {
            say(source, String.format(Locale.ROOT, "%s   a %.3f km   e %.8f", type.id(), solar.flight.radius() * km,
                    solar.flight.eccentricity()));
        }
        var primary = type.primary == null ? solar.sun(container) : solar.find(container, type.primary);
        if (primary == null) return fail(source, "Primary unavailable.");
        var host = solar.contact(container, type == Celestial.SATELLITE ? solar.flight.target() : primary.getUniqueId());
        if (host == null) return fail(source, "Primary unavailable.");
        var velocity = OrbitalSpace.velocity(body, container.physicsSystem().getPipeline(), new Vector3d());
        return say(source, String.format(Locale.ROOT, "%s / %s   r %.3f km   v %.6f km/s", type.id(), host.type(),
                center(body).distance(host.center()) * km, velocity.distance(host.velocity()) * km / OrbitMath.TIME_SCALE));
    }

    private int showSystem(CommandSourceStack source) {
        ServerLevel level = PlanetaryWorld.orbit(source.getServer());
        if (level == null) return fail(source, "Choose the Cubical Solar System world preset.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var entries = solar.snapshot(container).entries();
        for (var entry : entries) {
            if (entry.type().fragment()) continue;
            Vector3d p = entry.center();
            var type = entry.type();
            String field = entry.mass() == 0 ? "" : String.format(Locale.ROOT,
                    "  %.3f g  range %.1f  escape %.2f blocks/s",
                    type.surfaceGravityRatio(), type.gravityRange(), type.escapeSpeed(entry.mass(), entry.side() * 0.5));
            say(source, String.format(Locale.ROOT, "%s  %.1f %.1f %.1f  %s%s", type.id(), p.x, p.y, p.z, entry.id(), field));
        }
        int dormant = solar.dormant().size();
        return say(source, (entries.size() + dormant) + " orbital bodies (" + dormant + " dormant).");
    }

    private static int fail(CommandSourceStack source, String reason) {
        source.sendFailure(Component.literal(reason));
        return 0;
    }

    private static int say(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private int assemble(CommandSourceStack source, BlockPos a, BlockPos b) {
        ServerLevel level = source.getLevel();
        int x = Math.min(a.getX(), b.getX()), y = Math.min(a.getY(), b.getY()), z = Math.min(a.getZ(), b.getZ());
        int X = Math.max(a.getX(), b.getX()), Y = Math.max(a.getY(), b.getY()), Z = Math.max(a.getZ(), b.getZ());
        long w = (long) X - x + 1, h = (long) Y - y + 1, d = (long) Z - z + 1;
        if (w > 32 || h > 32 || d > 32 || w * h * d > MAX_VOLUME)
            return fail(source, "Selection exceeds 32 blocks per axis or 4096 total cells.");
        if (y < level.getMinBuildHeight() || Y >= level.getMaxBuildHeight() ||
                !level.getWorldBorder().isWithinBounds(a) || !level.getWorldBorder().isWithinBounds(b))
            return fail(source, "Selection is outside the world bounds.");

        List<BlockPos> blocks = new ArrayList<>();
        double mass = 0;
        for (BlockPos p : BlockPos.betweenClosed(x,y,z,X,Y,Z)) {
            if (!level.hasChunkAt(p) || Sable.HELPER.isInPlotGrid(level, p.getX() >> 4, p.getZ() >> 4))
                return fail(source, "Selection contains unloaded chunks or Sable's internal plot storage.");
            BlockState state = level.getBlockState(p);
            if (state.isAir() || state.getBlock() instanceof SunlightBlock) continue;
            if (state.hasBlockEntity()) {
                var entity = level.getBlockEntity(p);
                if (!(entity instanceof KineticBlockEntity || entity instanceof FluidPipeBlockEntity || entity instanceof GravityGenerator
                        || net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())
                            .getNamespace().equals("computercraft")))
                    return fail(source, "Unsupported block entity in assembly: " + p.toShortString());
            }
            if (state.getDestroySpeed(level, p) < 0 || !state.getFluidState().isEmpty()
                    || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.MOVING_PISTON))
                return fail(source, "Cannot assemble fluid, unbreakable or transient blocks: " + p.toShortString());
            mass += PhysicsBlockPropertyHelper.getMass(level, p, state);
            blocks.add(p.immutable());
        }
        if (blocks.isEmpty() || !Double.isFinite(mass) || mass <= 0 || !connected(blocks))
            return fail(source, "Select one face-connected structure with positive Sable mass.");
        ServerSubLevel body = buildBody(level, blocks);
        if (body.isRemoved() || body.getMassTracker().isInvalid())
            return fail(source, "Sable did not produce a valid positive-mass rigid body. Check the server log.");
        if (isSpace(level) && source.getEntity() != null) OrbitalSpace.attach(body, OrbitalSpace.offset(source.getEntity()));
        return say(source, "Assembled " + blocks.size() + " blocks. UUID: " + body.getUniqueId());
    }

    private static boolean connected(List<BlockPos> blocks) {
        Set<BlockPos> remaining = new HashSet<>(blocks);
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        todo.add(blocks.getFirst());
        remaining.remove(blocks.getFirst());
        while (!todo.isEmpty()) {
            BlockPos next = todo.removeFirst();
            for (Direction dir : Direction.values()) {
                BlockPos neighbor = next.relative(dir);
                if (remaining.remove(neighbor)) todo.addLast(neighbor);
            }
        }
        return remaining.isEmpty();
    }

    private static ServerSubLevel buildBody(ServerLevel level, List<BlockPos> blocks) {
        BlockPos a = blocks.getFirst();
        int x=a.getX(), y=a.getY(), z=a.getZ(), X=x,Y=y,Z=z;
        for (BlockPos p : blocks) {
            x=Math.min(x,p.getX()); y=Math.min(y,p.getY()); z=Math.min(z,p.getZ());
            X=Math.max(X,p.getX()); Y=Math.max(Y,p.getY()); Z=Math.max(Z,p.getZ());
        }
        return SubLevelAssemblyHelper.assembleBlocks(level, a, blocks, new BoundingBox3i(x,y,z,X,Y,Z));
    }

    private int demo(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (!PlanetaryWorld.inOrbit(level, source.getPosition().x, source.getPosition().z))
            return fail(source, "Run the demo in open space.");
        var solar = system(level, SubLevelContainer.getContainer(level));
        if (solar.demo != null) return fail(source, "A demo is already registered in this server session.");
        BlockPos p = BlockPos.containing(source.getPosition()).above(3);
        List<BlockPos> heavy = List.of(p.west(6), p.west(6).north(), p.west(6).above(), p.west(6).above().north());
        List<BlockPos> light = List.of(p.east(6));
        List<BlockPos> placements = new ArrayList<>(heavy);
        placements.addAll(light);
        for (BlockPos at : placements) {
            if (at.getY() < level.getMinBuildHeight() || at.getY() >= level.getMaxBuildHeight() ||
                    !level.getWorldBorder().isWithinBounds(at) ||
                    Sable.HELPER.isInPlotGrid(level, at.getX() >> 4, at.getZ() >> 4))
                return fail(source, "Move the demo to an empty place inside the world bounds.");
            level.getChunkAt(at);
            if (!level.getBlockState(at).isAir()) return fail(source, "Demo needs clear space 6 blocks east and west.");
        }
        for (BlockPos at : placements) level.setBlock(at, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
        ServerSubLevel a = buildBody(level, heavy);
        ServerSubLevel b = buildBody(level, light);
        a.setName("Orbit Demo Heavy");
        b.setName("Orbit Demo Light");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        container.addForceLoadTicket(a, pin, Unit.INSTANCE);
        container.addForceLoadTicket(b, pin, Unit.INSTANCE);
        solar.demo = new OrbitDemo(a.getUniqueId(), b.getUniqueId());
        return say(source, "Demo created. Heavy " + a.getUniqueId() + "; light " + b.getUniqueId()
                + ". /sableorbit status for orbit telemetry; /sableorbit unpin <UUID> releases each pin.");
    }

    private int status(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (!isSpace(level)) return fail(source, "Choose the Cubical Solar System world preset.");
        var demo = system(level, SubLevelContainer.getContainer(level)).demo;
        if (demo == null) return say(source, "No demo registered this session.");
        return say(source, demo.summary());
    }

    private static ServerSubLevel resolve(ServerLevel level, String id) {
        try {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            return container != null && container.getSubLevel(UUID.fromString(id)) instanceof ServerSubLevel s
                    && !s.isRemoved() ? s : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private int pin(CommandSourceStack source, String id, boolean enabled) {
        ServerLevel level = source.getLevel();
        ServerSubLevel body = resolve(level, id);
        if (body == null) return fail(source, "No loaded Sable body with that UUID in this dimension.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        boolean changed = enabled ? container.addForceLoadTicket(body, pin, Unit.INSTANCE)
                : container.removeForceLoadTicket(body, pin, Unit.INSTANCE);
        return say(source, changed ? (enabled ? "Body pinned." : "Body unpinned.") : "Pin unchanged.");
    }

    private int velocity(CommandSourceStack source, String id, Vector3d target) {
        ServerSubLevel body = resolve(source.getLevel(), id);
        if (body == null) return fail(source, "No loaded Sable body with that UUID in this dimension.");
        var handle = RigidBodyHandle.of(body);
        if (handle == null || !target.isFinite()) return fail(source, "Invalid physics body or velocity.");
        OrbitDemo.setVelocity(handle, target);
        return say(source, "Set velocity to " + target.x + ", " + target.y + ", " + target.z + " blocks/s.");
    }
}
