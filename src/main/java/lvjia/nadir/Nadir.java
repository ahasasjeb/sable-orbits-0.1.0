package lvjia.nadir;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.mixinterface.block_properties.BlockStateExtension;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyTypes;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import lvjia.nadir.command.OrbitCommands;
import lvjia.nadir.fleet.Fleet;
import lvjia.nadir.fleet.FleetDrive;
import lvjia.nadir.gravity.GravityDevices;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.imaging.PhotoPrinter;
import lvjia.nadir.imaging.device.CameraDevices;
import lvjia.nadir.imaging.device.CameraPeripheral;
import lvjia.nadir.lab.Showcase;
import lvjia.nadir.network.OrbitNetwork;
import lvjia.nadir.satellite.OrbitComputers;
import lvjia.nadir.satellite.SatelliteBlock;
import lvjia.nadir.satellite.SatelliteSounds;
import lvjia.nadir.satellite.Workshop;
import lvjia.nadir.thruster.Thrusters;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.EarthRotation;
import lvjia.nadir.universe.Fragments;
import lvjia.nadir.universe.Gravity;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarPlasmaBlock;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.universe.SunlightBlock;
import lvjia.nadir.universe.SurfaceBlock;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.PlanetTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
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

@Mod(Nadir.ID)
public final class Nadir {
    public static final String ID = "sable_orbits";
    public static final boolean COMPUTERS = net.neoforged.fml.ModList.get().isLoaded("computercraft");
    public static final ResourceLocation SPACE = ResourceLocation.fromNamespaceAndPath(ID, "space");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    public static final DeferredBlock<SurfaceBlock> CORE = BLOCKS.register("planet_core", SurfaceBlock::new);
    public static final DeferredBlock<SolarPlasmaBlock> SOLAR_PLASMA = BLOCKS.register("solar_plasma", SolarPlasmaBlock::new);
    public static final DeferredBlock<Block> MASS_CORE = BLOCKS.register("mass_core",
            () -> new Block(Block.Properties.of().strength(-1, 3_600_000).noLootTable()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredBlock<SatelliteBlock> SATELLITE = BLOCKS.register("satellite", () -> new SatelliteBlock(false));
    public static final DeferredBlock<SatelliteBlock> PANEL = BLOCKS.register("solar_panel", () -> new SatelliteBlock(true));
    private static final DeferredBlock<SunlightBlock> SUNLIGHT = BLOCKS.register("sunlight", SunlightBlock::new);
    public static final SubLevelLoadingTicketType<String> ORBIT = SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(ID, "orbit"), Codec.STRING);
    private final OrbitCommands commands = new OrbitCommands();
    private final OrbitNetwork network = new OrbitNetwork();
    private static final Map<ServerLevel, SolarSystem> systems = new WeakHashMap<>();

    public Nadir(IEventBus modBus) {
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
    public void start(ServerStartedEvent event) {
        var server = event.getServer();
        var ground = server.overworld();
        if (!PlanetaryWorld.isSurface(ground) && !Showcase.isLab(ground.getChunkSource().getGenerator())) return;
        var space = PlanetaryWorld.orbit(server);
        if (space == null) return;
        // Build the persistent plots during world setup, before the first player joins.
        var container = SubLevelContainer.getContainer(space);
        if (container != null) system(space, container).generate(container);
    }

    @SubscribeEvent
    public void stopping(ServerStoppingEvent event) {
        var server = event.getServer();
        var space = PlanetaryWorld.orbit(server);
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
        boolean planetary = PlanetaryWorld.isSurface(level);
        if (!level.players().isEmpty()) solar.generate(container);
        // Persistent Sable tickets keep satellite plots loaded, but vanilla can
        // stop ticking their block entities after 300 empty ticks. Keep their
        // machinery alive even without CC or an already generated solar system.
        if (level.players().isEmpty() && solar.hasSatellites())
            level.resetEmptyTime();
        if (!solar.exists()) return;
        if (planetary) EarthRotation.sync(level, container, solar);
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
            if (planetary && serverTick % 4 == 0) {
                GravityFields.setOrbit(level, solar.snapshot(container, true));
            }
            return;
        }
        solar.resume();
        if (COMPUTERS) Fleet.tick(level, container, solar);
        if (level.getGameTime() % 4 == 0) solar.updateFlights(container);
        if (level.getGameTime() % 4 != 0 && !level.tickRateManager().isFrozen()) return;
        if (!planetary) SUNLIGHT.get().update(level, solar.sun(container), Celestial.SUN.side);
        if (!planetary && level.players().isEmpty()) return;
        var snapshot = solar.snapshot(container, level.players().isEmpty());
        if (planetary) GravityFields.setOrbit(level, snapshot);
        for (var player : level.players()) {
            var visible = snapshot.near(OrbitalSpace.position(player), solar.dormant(), OrbitalSpace.offset(player));
            PacketDistributor.sendToPlayer(player, visible);
        }
    }

    @SubscribeEvent
    public void onMobJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Mob mob)) return;
        if (!isSpace(level) || PlanetaryWorld.isSurface(level.getServer().overworld())) return;
        if (mob.getSpawnType() != MobSpawnType.STRUCTURE
                && !mob.getTags().contains("sable_orbits_crew")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void playerTick(PlayerTickEvent.Pre event) {
        GravityFields.tickPlayer(event.getEntity());
    }

    public static boolean isSpace(Level level) {
        return level.dimension().location().equals(SPACE) || PlanetaryWorld.isSurface(level);
    }

    private static Celestial orbitTicket(ServerLevel level, SubLevel body) {
        var info = SubLevelContainer.getContainer(level).getAllTickets().get(body.getUniqueId());
        if (info == null) return null;
        for (var ticket : info.tickets()) {
            if (ticket.type().equals(ORBIT)) return Celestial.byId((String) ticket.key());
        }
        return null;
    }

    public static double naturalMass(ServerLevel level, BlockPos pos, BlockState state) {
        if (!isSpace(level)) return 0;
        var body = Sable.HELPER.getContaining(level, pos);
        if (body == null) return 0;
        var type = orbitTicket(level, body);
        if (type == null) return 0;
        if (state.getBlock() instanceof SurfaceBlock) {
            // getMass returns zero for a non-colliding carrier. Read the configured
            // multiplier directly, keeping sub-block binaries collision-free.
            double multiplier = ((BlockStateExtension) state).sable$getProperty(PhysicsBlockPropertyTypes.MASS.get());
            return multiplier * type.coreMass;
        }
        if (type.side > 0 && PlanetaryWorld.isSurface(level)) {
            var origin = body.getPlot().getCenterBlock();
            if (pos.equals(origin) && state.is(MASS_CORE.get())) {
                return type.blockMass(true) + ((PlanetTerrain.Mass) body.getPlot()).sableOrbits$calibration();
            }
            int r = type.solidRadius();
            if (Math.abs(pos.getX() - origin.getX()) <= r && Math.abs(pos.getY() - origin.getY()) <= r
                    && Math.abs(pos.getZ() - origin.getZ()) <= r && state.isCollisionShapeFullBlock(level, pos)) {
                return type.blockMass(false);
            }
            return 0;
        }
        boolean ice = state.is(BlockTags.ICE);
        if (!ice && !Fragments.isMaterial(state.getBlock())) return 0;
        if (ice && type == Celestial.ICE) return 0.005;
        if (type == Celestial.TROJAN && Fragments.isRock(state.getBlock())) return 0.005;
        return type.belt() ? 0.005 : 0;
    }

    public static Vector3d center(ServerSubLevel body) {
        var point = body.logicalPose().transformPosition(new Vector3d(body.getMassTracker().getCenterOfMass()));
        return OrbitalSpace.global(body, point);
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
