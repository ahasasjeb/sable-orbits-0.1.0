package dev.sableorbits;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;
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
    private static final ResourceLocation SPACE = ResourceLocation.fromNamespaceAndPath(ID, "space");
    private static final Logger LOG = LogUtils.getLogger();
    private static final Vector3dc ZERO = new Vector3d();
    private static final int MAX_VOLUME = 4096;
    private final SubLevelLoadingTicketType<Unit> pin =
            SubLevelLoadingTicketType.create(ResourceLocation.fromNamespaceAndPath(ID, "pin"), Unit.CODEC);
    private final Map<ServerLevel, Demo> demos = new WeakHashMap<>();

    public SableOrbits() {
        NeoForge.EVENT_BUS.register(this);
        SableEventPlatform.INSTANCE.onPhysicsTick(this::beforeStep);
        SableEventPlatform.INSTANCE.onPostPhysicsTick(this::afterStep);
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent ignored) {
        demos.clear();
    }

    @SubscribeEvent
    public void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sableorbit")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("assemble")
                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                        .executes(ctx -> assemble(ctx.getSource(), BlockPosArgument.getBlockPos(ctx, "from"),
                                                BlockPosArgument.getBlockPos(ctx, "to"))))))
                .then(Commands.literal("demo").executes(ctx -> demo(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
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

    private static boolean isSpace(ServerLevel level) {
        return level.dimension().location().equals(SPACE);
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
            if (state.isAir()) continue;
            if (state.hasBlockEntity())
                return fail(source, "This prototype does not move block entities: " + p.toShortString());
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

    private static Vector3d center(ServerSubLevel body) {
        return body.logicalPose().transformPosition(new Vector3d(body.getMassTracker().getCenterOfMass()));
    }

    private record Body(ServerSubLevel rigid, double mass, Vector3d center, Vector3d impulse) {}

    private void beforeStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level)) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        Demo demo = demos.get(level);
        if (demo != null && !demo.started) demo.start(container, system);
        if (container.getAllSubLevels().size() < 2) return;

        List<Body> bodies = new ArrayList<>();
        for (ServerSubLevel rigid : container.getAllSubLevels()) {
            if (rigid.isRemoved() || rigid.getMassTracker().isInvalid()) continue;
            double mass = rigid.getMassTracker().getMass();
            Vector3d center = center(rigid);
            if (Double.isFinite(mass) && center.isFinite()) bodies.add(new Body(rigid, mass, center, new Vector3d()));
        }
        Vector3d delta = new Vector3d();
        for (int i = 0; i < bodies.size(); i++) {
            Body a = bodies.get(i);
            for (int j = i + 1; j < bodies.size(); j++) {
                Body b = bodies.get(j);
                b.center.sub(a.center, delta);
                double r2 = delta.lengthSquared();
                if (r2 < 1e-12 || !Double.isFinite(r2)) continue;
                delta.mul(OrbitMath.impulseFactor(r2, a.mass, b.mass, dt));
                a.impulse.add(delta);
                b.impulse.sub(delta);
            }
        }
        PhysicsPipeline pipeline = system.getPipeline();
        for (Body b : bodies) {
            if (!b.impulse.isFinite() || b.impulse.lengthSquared() < 1e-20) continue;
            b.rigid.logicalPose().transformNormalInverse(b.impulse);
            pipeline.applyLinearAndAngularImpulse(b.rigid, b.impulse, ZERO, true);
        }
    }

    private void afterStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level)) return;
        Demo demo = demos.get(level);
        if (demo == null || !demo.started || demo.lost) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container != null) demo.sample(container, dt);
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
                    .normalize(OrbitMath.circularRelativeSpeed(relative.lengthSquared(),mA,mB));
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
