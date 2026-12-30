package dev.sableorbits.fleet;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.sableorbits.test.TerminalText;
import dev.sableorbits.thruster.ThrusterEntity;
import dev.sableorbits.universe.SolarSystem;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

public final class FleetTest {
    public static void run(GameTestHelper h, ServerLevel space, ServerSubLevelContainer container, SolarSystem solar) {
        boolean extended = "1".equals(System.getenv("SABLE_ORBITS_TEST_FLEET"));
        int count = extended ? Math.min(3, FleetRoute.plan(space.getSeed()).length) : 1;
        for (int id = 1; id <= count; id++) {
            checkShip(h, space, container, solar, id, count == 3, extended && id == Math.min(2, count));
        }
    }

    private static void checkShip(GameTestHelper h, ServerLevel space, ServerSubLevelContainer container,
                                  SolarSystem solar, int id, boolean allSizes, boolean testRefuel) {
        var ship = Fleet.launch(space, container, solar, id);
        h.assertTrue(ship != null && ship == Fleet.launch(space, container, solar, id), "Duplicate or missing ship");
        // This test has no tracking player in space. Keep the plot ticking only during the test.
        container.addForceLoadTicket(ship, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
        var route = Fleet.get(space).route(ship);
        if (allSizes) h.assertTrue(route.size() == FleetRoute.Size.values()[id - 1], "Missing ship size " + id);
        var console = ship.getPlot().getCenterBlock();
        var computer = (AbstractComputerBlockEntity) space.getBlockEntity(console);
        var barrel = (BarrelBlockEntity) space.getBlockEntity(console.offset(FleetHull.BUNKER));
        // No player tracks this area. ServerLevel.getEntities excludes entities in hidden chunks.
        var manifest = ship.getUserDataTag();
        var pilot = manifest.hasUUID(FleetHull.PILOT) ? manifest.getUUID(FleetHull.PILOT) : null;
        System.out.println("FLEET_BOARD pilot=" + pilot + " id=" + ship.getUniqueId() + " mass="
                + ship.getMassTracker().getMass() + " position=" + ship.logicalPose().position());
        // Bring each tank to its refuelling threshold so whichever ports Lua chooses must draw from the bunker.
        if (testRefuel) {
            for (var face : Direction.values()) {
                var engine = (ThrusterEntity) space.getBlockEntity(FleetHull.nozzle(console, route.size(), face));
                h.assertTrue(engine != null && engine.tank.getFluidAmount() == ThrusterEntity.CAPACITY, "Initial tank");
                engine.tank.setFluid(new FluidStack(Fluids.LAVA, 1000));
            }
        }
        h.runAfterDelay(210, () -> {
            var cc = computer.getServerComputer();
            if ((allSizes || testRefuel) && cc != null) {
                var term = cc.getTerminalState().create();
                for (int row = 0; row < term.getHeight(); row++) {
                    var line = TerminalText.line(term, row);
                    if (!line.isEmpty()) System.out.println("FLEET_LUA " + id + " " + line);
                }
            }
            int lava = 0;
            int powered = 0;
            for (var face : Direction.values()) {
                var engine = (ThrusterEntity) space.getBlockEntity(FleetHull.nozzle(console, route.size(), face));
                h.assertTrue(engine != null && engine.advanced && !engine.creative(), "Missing lava thruster " + face);
                System.out.println("FLEET_PORT " + face + " rpm=" + engine.getSpeed() + " tank="
                        + engine.tank.getFluidAmount() + " throttle=" + engine.throttle());
                lava += engine.tank.getFluidAmount();
                if (Math.abs(engine.getSpeed()) > 0) powered++;
            }
            System.out.println("FLEET_TEST size=" + route.size() + " CC=" + computer.getComputerID()
                    + " powered=" + powered + " lava=" + lava + " pilot=" + pilot
                    + " position=" + ship.logicalPose().position());
            int used = route.size().buckets - barrel.countItem(Items.LAVA_BUCKET);
            int initial = 6 * (testRefuel ? 1000 : ThrusterEntity.CAPACITY);
            if (testRefuel) {
                h.assertTrue(used > 0 && lava > initial, "No fuel drawn from reserve");
                h.assertTrue(barrel.countItem(Items.BUCKET) == used, "Lost empty buckets");
            } else {
                h.assertTrue(used == 0, "Missing lava reserve");
            }
            h.assertTrue(pilot != null, "No seated villager pilot");
            h.assertTrue(cc != null && cc.isOn(), "Console not running");
            h.assertTrue(powered == 6 && lava < initial + used * 1000, "CC pilot failed to burn lava");
            container.removeForceLoadTicket(ship, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
        });
    }
}
