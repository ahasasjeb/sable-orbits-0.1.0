package dev.sableorbits;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.fluids.pipes.FluidPipeBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

@Mod(SableOrbits.ID)
public final class SableOrbits {
    public static final String ID = "sable_orbits";
    static final ResourceLocation SPACE = ResourceLocation.fromNamespaceAndPath(ID, "space");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    static final DeferredBlock<SurfaceBlock> STAR_SHELL = BLOCKS.register("star_shell", () -> new SurfaceBlock(15));
    static final DeferredBlock<SurfaceBlock> MANTLE = BLOCKS.register("mantle", () -> new SurfaceBlock(0));
    static final DeferredBlock<SurfaceBlock> CRUST = BLOCKS.register("crust", () -> new SurfaceBlock(0));
    static final DeferredBlock<SurfaceBlock> DEBRIS = BLOCKS.register("debris", () -> new SurfaceBlock(0));
    private static final DeferredBlock<SunlightBlock> SUNLIGHT = BLOCKS.register("sunlight", SunlightBlock::new);
    static final SubLevelLoadingTicketType<String> ORBIT = SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(ID, "orbit"), Codec.STRING);
    private static final Logger LOG = LogUtils.getLogger();
    private static final Vector3dc ZERO = new Vector3d();
    private static final int MAX_VOLUME = 4096;
    private static final long ORBIT_REQUEST_INTERVAL_MS = 250;
    private final SubLevelLoadingTicketType<Unit> pin =
            SubLevelLoadingTicketType.create(ResourceLocation.fromNamespaceAndPath(ID, "pin"), Unit.CODEC);
    private final Map<ServerLevel, Demo> demos = new WeakHashMap<>();
    private final Map<ServerLevel, SolarSystem> systems = new WeakHashMap<>();
    private final Map<ServerPlayer, Long> lastOrbitRequest = new WeakHashMap<>();

    public SableOrbits(IEventBus modBus) {
        BLOCKS.register(modBus);
        Thrusters.register(modBus);
        modBus.addListener(this::registerPackets);
        NeoForge.EVENT_BUS.register(this);
        SableEventPlatform.INSTANCE.onPhysicsTick(this::beforeStep);
        SableEventPlatform.INSTANCE.onPostPhysicsTick(this::afterStep);
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent ignored) {
        demos.clear();
        systems.clear();
        lastOrbitRequest.clear();
    }

    private void registerPackets(RegisterPayloadHandlersEvent event) {
        // Both ends derive preset geometry and prediction constants from the same scale.
        var registrar = event.registrar("10");
        registrar.playToClient(SystemSnapshot.TYPE, SystemSnapshot.CODEC,
                (snapshot, context) -> SystemSnapshot.clientHandler.accept(snapshot));
        registrar.playToClient(OrbitFrame.TYPE, OrbitFrame.CODEC,
                (frame, context) -> OrbitFrame.clientHandler.accept(frame));
        registrar.playToServer(OrbitFrame.Request.TYPE, StreamCodec.unit(OrbitFrame.Request.INSTANCE), (request, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !isSpace(player.level())) return;
            long now = Util.getMillis();
            Long previous = lastOrbitRequest.get(player);
            if (previous != null && now - previous < ORBIT_REQUEST_INTERVAL_MS) return;
            ServerLevel level = player.serverLevel();
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) return;
            lastOrbitRequest.put(player, now);
            context.reply(OrbitFrame.capture(container, system(level, container), player.position()));
        });
    }

    private SolarSystem system(ServerLevel level, ServerSubLevelContainer container) {
        return systems.computeIfAbsent(level, ignored -> new SolarSystem(container));
    }

    @SubscribeEvent
    public void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isSpace(level)) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        SolarSystem solar = system(level, container);
        if (!level.players().isEmpty()) solar.generate(container);
        if (!solar.exists()) return;
        int serverTick = level.getServer().getTickCount();
        if (serverTick % 4 == 0 || level.tickRateManager().isFrozen() && level.tickRateManager().runsNormally()) {
            solar.updateBelt(container);
        }
        if (!level.tickRateManager().runsNormally()) {
            // Sable suspends the entire container during /tick freeze, including
            // tracking. Players can still fly and teleport between distant plots.
            for (ServerSubLevel body : container.getAllSubLevels()) body.updateLastPose();
            container.trackingSystem().tick(container);
            solar.syncFrozen(level, container, serverTick);
            return;
        }
        solar.resume();
        if (level.getGameTime() % 4 != 0 && !level.tickRateManager().isFrozen()) return;
        SUNLIGHT.get().update(level, solar.sun(container), Celestial.SUN.side);
        if (!level.players().isEmpty()) {
            var snapshot = solar.snapshot(container);
            for (var player : level.players()) {
                PacketDistributor.sendToPlayer(player, snapshot.near(player.position(), solar.dormant()));
            }
        }
    }

    @SubscribeEvent
    public void register(RegisterCommandsEvent event) {
        var view = Commands.literal("view");
        var lagrange = Commands.literal("lagrange");
        for (Celestial type : Celestial.values()) {
            if (type.fragment()) continue;
            var body = Commands.literal(type.id()).executes(ctx -> viewBody(ctx.getSource(), type));
            if (type.primary == null && type != Celestial.SUN && type != Celestial.WATER && !type.namedAsteroid()) {
                lagrange.then(Commands.literal(type.id()).executes(ctx -> lagrange(ctx.getSource(), type, null)));
                for (Lagrange point : Lagrange.values()) {
                    body.then(Commands.literal(point.id()).executes(ctx -> lagrange(ctx.getSource(), type, point)));
                }
            }
            view.then(body);
        }
        event.getDispatcher().register(Commands.literal("sableorbit")
                .requires(source -> source.hasPermission(2))
                .then(view)
                .then(lagrange)
                .then(Commands.literal("assemble")
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                        .executes(ctx -> assemble(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "from"),
                                                BlockPosArgument.getBlockPos(ctx, "to"))))))
                .then(Commands.literal("demo").executes(ctx -> demo(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("system").executes(ctx -> showSystem(ctx.getSource())))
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

    @SubscribeEvent
    public void onMobJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !isSpace(event.getLevel())) return;
        if (event.getEntity() instanceof Mob mob && mob.getSpawnType() != MobSpawnType.STRUCTURE) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void playerTick(PlayerTickEvent.Pre event) {
        var player = event.getEntity();
        if (!isSpace(player.level())) return;
        player.resetFallDistance();
        if (player.isCreative() && !player.getAbilities().flying) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
        if (player.isFallFlying()) player.stopFallFlying();
    }

    public static boolean isSpace(Level level) {
        return level.dimension().location().equals(SPACE);
    }

    private static Celestial orbitTicket(ServerLevel level, BlockPos pos) {
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null) return null;
        var info = SubLevelContainer.getContainer(level).getAllTickets().get(body.getUniqueId());
        if (info == null) return null;
        for (var ticket : info.tickets()) {
            if (ticket.type().equals(ORBIT)) return Celestial.byId((String) ticket.key());
        }
        return null;
    }

    public static boolean waterPlanet(Level level, BlockPos pos) {
        return level instanceof ServerLevel server && isSpace(server)
                && orbitTicket(server, pos) == Celestial.WATER;
    }

    public static double naturalMass(ServerLevel level, BlockPos pos, BlockState state, double blockMass) {
        if (!isSpace(level)) return 0;
        if (state.getBlock() instanceof SurfaceBlock) {
            Celestial type = orbitTicket(level, pos);
            return type == null ? 0 : blockMass * type.surfaceMassScale;
        }
        if (state.is(Blocks.WATER)) return waterPlanet(level, pos) ? 0.01 : 0;
        boolean ice = state.is(BlockTags.ICE);
        if (!ice && !Fragments.isMaterial(state.getBlock())) return 0;
        Celestial type = orbitTicket(level, pos);
        if (type == null) return 0;
        if (ice && type == Celestial.ICE) return 0.005;
        if (type == Celestial.TROJAN && Fragments.isRock(state.getBlock())) return 0.005;
        if (type.belt()) return 0.005;
        if (!type.namedAsteroid()) return 0;
        var body = Sable.HELPER.getContaining(level, pos);
        return Fragments.naturalMass(type, pos.subtract(body.getPlot().getCenterBlock()), state.getBlock());
    }

    private int lagrange(CommandSourceStack source, Celestial type, Lagrange view) throws CommandSyntaxException {
        ServerLevel level = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, SPACE));
        if (level == null) return fail(source, "Space is unavailable.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var sun = solar.sun(container);
        var planet = solar.find(container, type);
        if (sun == null || planet == null) return fail(source, "Sun or planet unavailable.");
        for (Lagrange point : Lagrange.values()) {
            if (view != null && point != view) continue;
            var state = point.locate(container.physicsSystem().getPipeline(), sun, planet, type);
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
            player.teleportTo(level, p.x + distance * Math.sin(yaw), p.y + 12 - player.getEyeHeight(),
                    p.z - distance * Math.cos(yaw), (float) Math.toDegrees(yaw),
                    (float) Math.toDegrees(Math.atan2(12, distance)));
        }
        return 1;
    }

    private int viewBody(CommandSourceStack source, Celestial type) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        ServerLevel level = source.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, SPACE));
        if (level == null) return fail(source, "Space is unavailable.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var sun = solar.sun(container);
        for (var entry : solar.snapshot(container).entries()) {
            if (entry.type() != type) continue;
            Vector3d target = entry.center();
            double yaw = 0;
            if (type != Celestial.SUN && sun != null) {
                Vector3d light = Celestial.center(sun, sun.logicalPose(), Celestial.SUN.side).sub(target);
                yaw = Math.atan2(light.x, -light.z) + Math.toRadians(25);
            }
            double distance = Math.max(24, entry.side() * switch (type) {
                case SUN -> 10;
                case WATER -> 1.5;
                default -> 7;
            });
            if (type.namedAsteroid()) {
                distance = type == Celestial.DIMORPHOS ? 8 : 14;
                // Look across the long axis to reveal the neck or the binary separation.
                Vector3f normal = entry.rotation().transformPositiveZ(new Vector3f());
                yaw = Math.atan2(normal.x, -normal.z) + Math.toRadians(12);
                if (type == Celestial.DIDYMOS) {
                    var moon = solar.find(container, Celestial.DIMORPHOS);
                    if (moon != null) {
                        Vector3d delta = center(moon).sub(target);
                        yaw = Math.atan2(delta.z, delta.x);
                        if (delta.length() < 20) {
                            target.fma(0.5, delta);
                            distance = 12 + delta.length() * 0.5;
                        }
                    }
                }
            }
            double pitch = Math.toRadians(switch (type) {
                case SUN -> 13;
                case VESTA -> -48;
                case ARROKOTH, EROS -> 39;
                default -> 25;
            });
            double horizontal = distance * Math.cos(pitch);
            player.teleportTo(level, target.x + horizontal * Math.sin(yaw),
                    target.y + distance * Math.sin(pitch) - player.getEyeHeight(),
                    target.z - horizontal * Math.cos(yaw), (float) Math.toDegrees(yaw), (float) Math.toDegrees(pitch));
            return 1;
        }
        return fail(source, "Body unavailable: " + type.id());
    }

    private int showSystem(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (!isSpace(level)) return fail(source, "Run system in sable_orbits:space.");
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        SolarSystem solar = system(level, container);
        solar.generate(container);
        var entries = solar.snapshot(container).entries();
        for (var entry : entries) {
            if (entry.type().fragment()) continue;
            Vector3d p = entry.center();
            say(source, String.format(Locale.ROOT, "%s  %.1f %.1f %.1f  %s", entry.type().id(), p.x, p.y, p.z, entry.id()));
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
            if (state.isAir() || state.is(SUNLIGHT.get())) continue;
            if (state.hasBlockEntity()) {
                var entity = level.getBlockEntity(p);
                if (!(entity instanceof KineticBlockEntity || entity instanceof FluidPipeBlockEntity))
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
        if (!isSpace(level)) return fail(source, "Run the demo in sable_orbits:space.");
        if (demos.containsKey(level)) return fail(source, "A demo is already registered in this server session.");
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
        demos.put(level, new Demo(a.getUniqueId(), b.getUniqueId()));
        return say(source, "Demo created. Heavy " + a.getUniqueId() + "; light " + b.getUniqueId()
                + ". /sableorbit status for orbit telemetry; /sableorbit unpin <UUID> releases each pin.");
    }

    private int status(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        if (!isSpace(level)) return fail(source, "Run status in sable_orbits:space.");
        Demo demo = demos.get(level);
        if (demo == null) return say(source, "No demo registered this session.");
        if (!demo.started) return say(source, "Demo is waiting for its first physics step.");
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
        setVelocity(RigidBodyHandle.of(body), target);
        return say(source, "Set velocity to " + target.x + ", " + target.y + ", " + target.z + " blocks/s.");
    }

    private static void setVelocity(RigidBodyHandle handle, Vector3d target) {
        Vector3d current = handle.getLinearVelocity(new Vector3d());
        handle.addLinearAndAngularVelocity(target.sub(current), ZERO);
    }

    static Vector3d center(ServerSubLevel body) {
        return body.logicalPose().transformPosition(new Vector3d(body.getMassTracker().getCenterOfMass()));
    }

    private void beforeStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level) || !level.tickRateManager().runsNormally()) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        Demo demo = demos.get(level);
        if (demo != null && !demo.started) demo.start(container, system);
        SolarSystem family = system(level, container);
        if (container.getAllSubLevels().size() < 2) return;
        boolean solar = family.exists();
        new Gravity(dt, solar ? OrbitMath.SOLAR_G : OrbitMath.G).step(container.getAllSubLevels(), system.getPipeline(), family);
        if (solar && demo != null && demo.started && !demo.lost) {
            ServerSubLevel a = Demo.loaded(container, demo.heavy);
            ServerSubLevel b = Demo.loaded(container, demo.light);
            if (a != null && b != null) {
                new Gravity(dt, OrbitMath.G - OrbitMath.SOLAR_G).step(List.of(a, b), system.getPipeline(), null);
            }
        }
    }

    private void afterStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level) || !level.tickRateManager().runsNormally()) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        system(level, container).correctRounding(container, dt);
        Demo demo = demos.get(level);
        if (demo == null || !demo.started || demo.lost) return;
        demo.sample(container, dt);
    }

    private static final class Demo {
        final UUID heavy, light;
        boolean started, lost;
        int reported;
        double elapsed, phase, prevAngle, radius, minR, maxR, mA, mB, maxBarycenterDrift, lastA, lastB;
        Vector3d initialBarycenter;

        Demo(UUID a, UUID b) { heavy = a; light = b; }

        private static ServerSubLevel loaded(ServerSubLevelContainer c, UUID uuid) {
            if (!(c.getSubLevel(uuid) instanceof ServerSubLevel b) || b.isRemoved() || b.getMassTracker().isInvalid()) return null;
            return b;
        }

        void start(ServerSubLevelContainer c, SubLevelPhysicsSystem system) {
            ServerSubLevel a = loaded(c, heavy), b = loaded(c, light);
            if (a == null || b == null) return;
            mA = a.getMassTracker().getMass();
            mB = b.getMassTracker().getMass();
            Vector3d pa = center(a), pb = center(b);
            Vector3d relative = pb.sub(pa, new Vector3d());
            radius = minR = maxR = relative.length();
            prevAngle = Math.atan2(relative.z, relative.x);
            initialBarycenter = pa.mul(mA, new Vector3d()).fma(mB,pb).div(mA+mB);
            Vector3d tangent = relative.cross(new Vector3d(0,1,0),new Vector3d())
                    .normalize(OrbitMath.circularRelativeSpeed(relative.lengthSquared(),mA,mB,OrbitMath.G));
            setVelocity(system.getPhysicsHandle(a), tangent.mul(-mB/(mA+mB),new Vector3d()));
            setVelocity(system.getPhysicsHandle(b), tangent.mul( mA/(mA+mB),new Vector3d()));
            started = true;
            LOG.info("[sable_orbits] DEMO_START {}", summary());
        }

        void sample(ServerSubLevelContainer c, double dt) {
            ServerSubLevel a = loaded(c,heavy), b = loaded(c,light);
            if (a == null || b == null) { lost = true; LOG.warn("[sable_orbits] DEMO_LOST_BODY"); return; }
            Vector3d pa = center(a), pb = center(b);
            Vector3d r = pb.sub(pa,new Vector3d());
            double distance = r.length(), angle = Math.atan2(r.z,r.x);
            elapsed += dt;
            phase += Math.IEEEremainder(angle-prevAngle,2*Math.PI);
            prevAngle = angle;
            minR = Math.min(minR,distance); maxR = Math.max(maxR,distance);
            Vector3d center = pa.mul(mA,new Vector3d()).fma(mB,pb).div(mA+mB);
            maxBarycenterDrift = Math.max(maxBarycenterDrift, center.distance(initialBarycenter));
            lastA = pa.distance(center); lastB = pb.distance(center);
            int turns = (int)(Math.abs(phase)/(2*Math.PI));
            if (turns > reported && turns <= 10) {
                reported = turns;
                LOG.info("[sable_orbits] DEMO_ORBIT_COMPLETE {}",summary());
            }
        }

        String summary() {
            return String.format(Locale.ROOT,
                    "masses %.2f:%.2f | t=%.2fs | turns=%.3f | separation %.3f..%.3f (start %.3f) | radii %.3f / %.3f | max COM drift %.5f%s",
                    mA,mB,elapsed,Math.abs(phase)/(2*Math.PI),minR,maxR,radius,lastA,lastB,maxBarycenterDrift,
                    lost ? " | body unloaded or removed" : "");
        }
    }
}
