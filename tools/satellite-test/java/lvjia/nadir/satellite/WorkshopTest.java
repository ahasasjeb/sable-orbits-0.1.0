package lvjia.nadir.satellite;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.UUID;

final class WorkshopTest {
    static void run(GameTestHelper h, ServerLevel level, ServerSubLevelContainer container, SolarSystem solar, Runnable complete) {
        var overworld = h.getLevel();
        BlockPos tray = h.absolutePos(new BlockPos(3, 3, 3));
        var block = Workshop.FABRICATOR.get();
        overworld.setBlockAndUpdate(tray, block.defaultBlockState());
        var iron = new ItemEntity(overworld, tray.getX()+0.5, tray.getY()+0.8, tray.getZ()+0.5, new ItemStack(Items.IRON_BLOCK, 14));
        overworld.getBlockState(tray).entityInside(overworld, tray, iron);
        h.assertTrue(iron.getItem().getCount() == 1, "Fabrication must cost 13 iron blocks");
        var drops = overworld.getEntitiesOfClass(ItemEntity.class, new AABB(tray).inflate(2), e -> e.getItem().is(Workshop.KIT.get()));
        h.assertTrue(drops.size() == 1, "Expected one satellite kit");
        var center = Nadir.center(solar.find(container, Celestial.EARTH)).add(0, 64, 0);
        h.assertTrue(Workshop.deploy(level, center, drops.getFirst().getItem()), "Deployment failed");
        var flight = solar.users.craft.values().iterator().next();
        var body = (ServerSubLevel) container.getSubLevel(flight.craft);
        var core = body.getPlot().getCenterBlock();
        h.assertTrue(level.getBlockState(core).is(Workshop.CORE.get()) && flight.target == null, "Blank kit");
        h.runAfterDelay(12, () -> {
            h.assertTrue(flight.jets() == 0 && "coast".equals(flight.mission), "No computer but kit fired");
            h.assertTrue(flight.panels.equals(SolarTracking.REST), "Uncommanded panel rotation");
            var computer = ComputerTest.boot(level, core.south(), """
                    assert(orbit.isOnboard() and orbit.power().manufactured, "wrong spacecraft")
                    local panels = orbit.panels()
                    assert(not panels.automatic and panels.left.pitch == 0 and panels.right.tilt == 0, "panel defaults")
                    orbit.panel("left", 45, -20)
                    assert(orbit.panels().left.pitch == 45 and orbit.panels().right.pitch == 0, "independent wings")
                    local ok, why = pcall(orbit.panel, "both", 0, 91)
                    assert(not ok and why:find("俯仰角范围 -180 到 180，倾角范围 -90 到 90", 1, true),
                      "Unicode tilt error")
                    orbit.panel("both", "sun")
                    local aim = orbit.panels()
                    sleep(0.5)
                    assert(orbit.panels().left.pitch == aim.left.pitch, "unexpected auto tracking")
                    assert(orbit.power().generated > 0, "no power facing the sun")
                    assert(orbit.relative("earth").distance > 0)
                    local before = orbit.power()
                    local id = orbit.capture("depth",6144,3456)
                    local after = orbit.power()
                    assert(after.consumed - before.consumed >= 2138, "exposure energy")
                    assert(after.panels == 2, "panel count " .. after.panels)
                    assert(after.charge < before.charge, "battery delta")
                    orbit.fly("localBurn", 8,0,0, 1)
                    satcom.relay(true)
                    assert(satcom.link().repeater, "relay disabled")
                    orbit.setOrbit("earth", 60, 15, 10, 0, 0.1)
                    orbit.fly("hold")
                    repeat sleep(0.2) until orbit.photo(id).progress == 100
                    local header = orbit.readPhoto(id, 1)
                    assert(header:sub(2,4) == "PNG")
                    assert(header:sub(17,24)==string.char(0,0,24,0,0,0,13,128), "6K dimensions")
                    """);
            h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getTick() > 1500 || computer.getLabel() != null,
                    "Waiting for 6K exposure")).thenExecute(() -> {
                System.out.println("WORKSHOP_TEST computer=" + computer.getLabel() + " charge=" + flight.power.charge
                        + " panels=" + flight.power.panels + " used=" + flight.power.consumed);
                h.assertTrue("pass".equals(computer.getLabel()) && flight.radius == 60
                        && solar.flight.radius == StationKeeping.DEFAULT_AXIS + 4, "User satellite controller or isolation");
                var saved = flight.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
                h.assertTrue(Satellite.load(saved, level.registryAccess()).panels.equals(flight.panels), "Panel save");
                var snapshot = solar.snapshot(container);
                var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess());
                try {
                    SystemSnapshot.CODEC.encode(buf, snapshot);
                    h.assertTrue(SystemSnapshot.CODEC.decode(buf).equals(snapshot), "Panel snapshot");
                } finally {
                    buf.release();
                }
                var source = solar.find(container, Celestial.SATELLITE);
                var opposite = Nadir.center(solar.find(container, Celestial.EARTH)).mul(2).sub(Nadir.center(source));
                var receiver = new Vec3(opposite.x, opposite.y, opposite.z);
                double before = flight.power.charge;
                h.assertTrue(!solar.sight.clear(Nadir.center(source), opposite, null)
                        && SatelliteRadio.deliverable(source, level, receiver, 1024)
                        && flight.power.charge == before - 1, "Blocked path did not use powered relay");
                var miner = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Recovery"));
                miner.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
                miner.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
                double remaining = flight.power.charge;
                h.assertTrue(miner.gameMode.destroyBlock(core.west()), "Survival mining failed");
                var returned = miner.getInventory().items.stream().filter(s -> s.is(Workshop.KIT.get())).toList();
                h.assertTrue(returned.size() == 1 && Workshop.storedCharge(returned.getFirst()) == remaining,
                        "Mining should recover exactly one kit with remaining charge");
                System.out.println("WORKSHOP_TEST 6K PNG, relay and recovery passed");
                h.assertTrue(!solar.users.craft.containsKey(flight.craft) && level.isEmptyBlock(core)
                        && !level.isEmptyBlock(core.south()), "Dismantling consumed payload or left hardware");
                complete.run();
            });
        });
    }
}
