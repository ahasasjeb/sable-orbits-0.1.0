package dev.sableorbits;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.sableorbits.command.OrbitCommands;
import dev.sableorbits.fleet.Fleet;
import dev.sableorbits.fleet.FleetDrive;
import dev.sableorbits.gravity.GravityDevices;
import dev.sableorbits.gravity.GravityFields;
import dev.sableorbits.imaging.PhotoPrinter;
import dev.sableorbits.imaging.device.CameraDevices;
import dev.sableorbits.imaging.device.CameraPeripheral;
import dev.sableorbits.network.OrbitNetwork;
import dev.sableorbits.satellite.OrbitComputers;
import dev.sableorbits.satellite.SatelliteBlock;
import dev.sableorbits.satellite.SatelliteSounds;
import dev.sableorbits.satellite.Workshop;
import dev.sableorbits.thruster.Thrusters;
import dev.sableorbits.universe.Celestial;
import dev.sableorbits.universe.Fragments;
import dev.sableorbits.universe.Gravity;
import dev.sableorbits.universe.OrbitMath;
import dev.sableorbits.universe.SolarSystem;
import dev.sableorbits.universe.SunlightBlock;
import dev.sableorbits.universe.SurfaceBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.joml.Vector3d;

import java.util.Map;
import java.util.WeakHashMap;

@Mod(SableOrbits.ID)
public final class SableOrbits {
    public static final String ID = "sable_orbits";
    public static final boolean COMPUTERS = net.neoforged.fml.ModList.get().isLoaded("computercraft");
    public static final ResourceLocation SPACE = ResourceLocation.fromNamespaceAndPath(ID, "space");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    public static final DeferredBlock<SurfaceBlock> STAR_SHELL = BLOCKS.register("star_shell", () -> new SurfaceBlock(15));
    public static final DeferredBlock<SurfaceBlock> MANTLE = BLOCKS.register("mantle", () -> new SurfaceBlock(0));
    public static final DeferredBlock<SurfaceBlock> CRUST = BLOCKS.register("crust", () -> new SurfaceBlock(0));
    public static final DeferredBlock<SurfaceBlock> DEBRIS = BLOCKS.register("debris", () -> new SurfaceBlock(0));
    public static final DeferredBlock<SatelliteBlock> SATELLITE = BLOCKS.register("satellite", () -> new SatelliteBlock(false));
    public static final DeferredBlock<SatelliteBlock> PANEL = BLOCKS.register("solar_panel", () -> new SatelliteBlock(true));
    private static final DeferredBlock<SunlightBlock> SUNLIGHT = BLOCKS.register("sunlight", SunlightBlock::new);
    public static final SubLevelLoadingTicketType<String> ORBIT = SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(ID, "orbit"), Codec.STRING);
    private final OrbitCommands commands = new OrbitCommands();
    private final OrbitNetwork network = new OrbitNetwork();
    private static final Map<ServerLevel, SolarSystem> systems = new WeakHashMap<>();

    public SableOrbits(IEventBus modBus) {
        BLOCKS.register(modBus);
        SatelliteSounds.EVENTS.register(modBus);
        Thrusters.register(modBus);
        GravityDevices.register(modBus);
        EquipmentTab.register(modBus);
        FleetDrive.register(modBus);
        PhotoPrinter.register(modBus);
        CameraDevices.register(modBus);
        Workshop.register(modBus);
        if (COMPUTERS) {
            modBus.addListener(CameraPeripheral::register);
            OrbitComputers.register();
            Fleet.register();
        }
        modBus.addListener(network::register);
        NeoForge.EVENT_BUS.addListener(commands::register);
        NeoForge.EVENT_BUS.register(this);
        SableEventPlatform.INSTANCE.onPhysicsTick(this::beforeStep);
        SableEventPlatform.INSTANCE.onPostPhysicsTick(this::afterStep);
    }

    @SubscribeEvent
    public void stopping(ServerStoppingEvent event) {
        var server = event.getServer();
        var space = server.getLevel(ResourceKey.create(Registries.DIMENSION, SPACE));
        var solar = systems.get(space);
        if (solar == null || !solar.exists() || server.tickRateManager().isSprinting()) return;
        // The gameplay loop has already exited. 1.21.1 allows only 1 ms per
        // shutdown pass before pollTaskInternal stops polling chunk queues.
        // Draining Sable's physics tickets can exceed that before queued
        // generation tasks release their references. Keep polling through
        // the final save, without advancing any simulation ticks.
        server.tickRateManager().requestGameToSprint(1);
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent ignored) {
        systems.clear();
        network.clear();
    }

    public static SolarSystem system(ServerLevel level, ServerSubLevelContainer container) {
        return systems.computeIfAbsent(level, ignored -> new SolarSystem(container));
    }

    @SubscribeEvent
    public void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isSpace(level)) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        SolarSystem solar = system(level, container);
        if (!level.players().isEmpty()) solar.generate(container);
        // Persistent Sable tickets keep satellite plots loaded, but vanilla can
        // stop ticking their block entities after 300 empty ticks. Keep their
        // machinery alive even without CC or an already generated solar system.
        if (level.players().isEmpty() && solar.hasSatellites())
            level.resetEmptyTime();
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
        if (COMPUTERS) Fleet.tick(level, container, solar);
        if (level.getGameTime() % 4 == 0) solar.updateFlights(container);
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
    public void onMobJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !isSpace(event.getLevel())) return;
        if (event.getEntity() instanceof Mob mob && mob.getSpawnType() != MobSpawnType.STRUCTURE
                && !mob.getTags().contains("sable_orbits_crew")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void playerTick(PlayerTickEvent.Pre event) {
        var player = event.getEntity();
        if (!isSpace(player.level()) || GravityFields.active(player)) return;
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

    public static Vector3d center(ServerSubLevel body) {
        return body.logicalPose().transformPosition(new Vector3d(body.getMassTracker().getCenterOfMass()));
    }

    private void beforeStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level) || !level.tickRateManager().runsNormally()) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        SolarSystem family = system(level, container);
        if (container.getAllSubLevels().size() < 2) return;
        boolean solar = family.exists();
        if (family.demo != null) family.demo.beforeStep(container, system, dt, solar);
        new Gravity(dt, solar ? OrbitMath.SOLAR_G : OrbitMath.G).step(container.getAllSubLevels(), system.getPipeline(), family);
    }

    private void afterStep(SubLevelPhysicsSystem system, double dt) {
        ServerLevel level = system.getLevel();
        if (!isSpace(level) || !level.tickRateManager().runsNormally()) return;
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        var solar = system(level, container);
        solar.correctRounding(container, dt);
        if (solar.demo != null) solar.demo.sample(container, dt);
    }
}
