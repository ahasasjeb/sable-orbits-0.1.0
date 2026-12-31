package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.fleet.FleetTest;
import lvjia.nadir.gravity.GravityFieldTest;
import lvjia.nadir.gravity.VacuumFlightTest;
import lvjia.nadir.imaging.PhotoPrintTest;
import lvjia.nadir.imaging.device.CameraDeviceTest;
import lvjia.nadir.lab.ShowcaseTest;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.FragmentPieces;
import lvjia.nadir.universe.OrbitStorageTest;
import io.netty.buffer.Unpooled;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static lvjia.nadir.satellite.SatelliteMenu.Action.*;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class SatelliteGameTest {
    @GameTest(template = "end_city/base_floor", timeoutTicks = 1800)
    public static void satellite(GameTestHelper h) {
        var level = h.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Nadir.SPACE));
        h.assertTrue(level != null, "Space dimension missing");
        var container = SubLevelContainer.getContainer(level);
        var solar = Nadir.system(level, container);
        solar.generate(container);
        solar.generate(container);
        var craft = solar.find(container, Celestial.SATELLITE);
        var earth = solar.find(container, Celestial.EARTH);
        h.assertTrue(craft != null && earth != null, "Launch failed");
        var at = craft.getPlot().getCenterBlock();
        var mass = craft.getMassTracker().getMass();
        h.assertTrue(FragmentPieces.mask(craft, Celestial.SATELLITE) == 7, "Incorrect shape");
        h.assertTrue(solar.snapshot(container).entries().stream().filter(e -> e.type() == Celestial.SATELLITE).count() == 1, "Duplicate");
        h.assertTrue(solar.targets(container).size() > 2000, "Incomplete targets");
        h.assertTrue(Math.abs(Nadir.center(craft).distance(Nadir.center(earth)) - StationKeeping.DEFAULT_AXIS * (1 - StationKeeping.DEFAULT_ECCENTRICITY)) < 0.1, "Launch radius");
        System.out.println("SATELLITE_LAUNCH_MASS " + mass);
        var player = FakePlayerFactory.getMinecraft(level);
        var center = Nadir.center(craft);
        player.setPos(center.x, center.y, center.z + 2);
        player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        var blast = new Explosion(level, null, center.x, center.y, center.z, 4, false, Explosion.BlockInteraction.DESTROY);
        for (var pos : java.util.List.of(at.west(), at, at.east())) {
            var state = level.getBlockState(pos);
            player.gameMode.destroyBlock(pos);
            h.assertTrue(level.getBlockState(pos) == state, "Creative mining removed satellite block");
            h.assertTrue(!state.canEntityDestroy(level, pos, player), "Entity can remove satellite block");
            state.onExplosionHit(level, pos, blast, (drop, location) -> {});
            h.assertTrue(level.getBlockState(pos) == state, "Explosion removed satellite block");
        }
        level.setBlockAndUpdate(at.above(), Blocks.OBSIDIAN.defaultBlockState());
        var menu = new SatelliteMenu(1, solar, craft, at);
        h.assertTrue(menu.stillValid(player), "Menu reach");
        h.assertTrue(!menu.clickMenuButton(player, -1), "Accepted invalid button");
        for (int i = 0; i < 4; i++) {
            h.assertTrue(menu.clickMenuButton(player, PLUS_ONE.ordinal()), "Radius edit failed");
        }
        h.assertTrue(menu.clickMenuButton(player, FORWARD_30.ordinal()), "Phase edit failed");
        h.assertTrue(solar.flight.radius == StationKeeping.DEFAULT_AXIS, "Committed before apply");
        h.assertTrue(menu.clickMenuButton(player, APPLY.ordinal()), "Apply failed");
        h.assertTrue(solar.flight.radius == StationKeeping.DEFAULT_AXIS + 4, "Incorrect radius");
        var frame = solar.snapshot(container);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess());
        try {
            SystemSnapshot.CODEC.encode(buf, frame);
            h.assertTrue(SystemSnapshot.CODEC.decode(buf).equals(frame), "Snapshot roundtrip failed");
        } finally {
            buf.release();
        }
        GravityFieldTest.run(h);
        PhotoPrintTest.run(h);
        h.runAfterDelay(20, () -> OrbitStorageTest.run(h, solar, container));
        // GameTest ticks can run much faster than wall time. The 6K render and
        // the computer handshake share the asynchronous FIFO camera worker.
        boolean[] complete = {true, true, true};
        if (net.neoforged.fml.ModList.get().isLoaded("computercraft")) {
            complete[0] = complete[1] = complete[2] = false;
            ComputerTest.run(h, level, at, () -> complete[0] = true);
            ShowcaseTest.run(h, level, at, () -> complete[2] = true);
            FleetTest.run(h, level, container, solar);
            WorkshopTest.run(h, level, container, solar, () -> complete[1] = true);
        }
        h.runAfterDelay(320, () -> {
            var radius = Nadir.center(craft).distance(Nadir.center(earth));
            System.out.println("SATELLITE_BUILT_MASS " + craft.getMassTracker().getMass() + " RADIUS " + radius);
            h.assertTrue(craft.getMassTracker().getMass() > mass, "Payload has no mass");
            h.assertTrue(Math.abs(radius - StationKeeping.orbitRadius(solar.flight.radius, solar.flight.eccentricity, solar.flight.phase)) < 0.2, "Orbit not restored");
            player.gameMode.destroyBlock(at.above());
            h.assertTrue(level.isEmptyBlock(at.above()), "Satellite protection covered player build");
            // Keep this temporary plot out of the shared simulation until all other assertions finish.
            GravityFieldTest.runPlot(h, container);
        });
        h.runAfterDelay(360, () -> {
            // A permanent satellite plot must tick ordinary machinery too, not
            // just CC. Insert the item only after vanilla's 300-empty-tick limit.
            h.assertTrue(level.players().isEmpty() && level.getForcedChunks().isEmpty(), "Space is not idle");
            h.assertTrue(container.collectForceLoadedSubLevels().contains(craft), "Missing satellite loading ticket");
            level.setBlockAndUpdate(at.above(), Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(at.above(2), Blocks.HOPPER.defaultBlockState());
            h.assertTrue(level.getBlockEntity(at.above(2)) instanceof HopperBlockEntity, "Could not install satellite hopper");
            ((HopperBlockEntity) level.getBlockEntity(at.above(2))).setItem(0, new ItemStack(Items.COBBLESTONE));
        });
        h.runAfterDelay(420, () -> {
            h.assertTrue(level.getBlockEntity(at.above()) instanceof ChestBlockEntity, "Satellite chest unloaded");
            var chest = (ChestBlockEntity) level.getBlockEntity(at.above());
            h.assertTrue(chest.getItem(0).is(Items.COBBLESTONE), "Satellite machinery stopped while Space was empty");
            level.removeBlock(at.above(2), false);
            level.removeBlock(at.above(), false);
            System.out.println("SATELLITE_IDLE_MACHINERY_OK");
            VacuumFlightTest.onSatellite(h, level, craft);
            h.startSequence().thenWaitUntil(() -> h.assertTrue(complete[0] && complete[1] && complete[2],
                    "Waiting for the modem, flight lab and 6K camera")).thenExecute(() -> CameraDeviceTest.run(h));
        });
    }
}
