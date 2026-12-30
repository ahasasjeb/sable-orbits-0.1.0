package lvjia.nadir.lab;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.imaging.PhotoPrint;
import lvjia.nadir.satellite.Satellite;
import lvjia.nadir.satellite.StationKeeping;
import lvjia.nadir.test.TerminalText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Opt-in only. Drive the same keys used in the player-facing Flight Lab. */
@EventBusSubscriber(modid = Nadir.ID)
public final class ShowcaseSmoke {
    private static int stage;
    private static int after;

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        // The smoke server has no players. Simulate the operator staying at the ground console.
        server.overworld().resetEmptyTime();
        if (tick < 20 || tick < after || stage == 5) return;
        if (tick > 1400) {
            throw new IllegalStateException("SHOWCASE_TIMEOUT stage=" + stage);
        }
        var block = server.overworld().getBlockEntity(new BlockPos(0, -59, 0));
        if (!(block instanceof AbstractComputerBlockEntity pc) || pc.getServerComputer() == null) return;
        var computer = pc.getServerComputer();
        var space = server.getLevel(ResourceKey.create(Registries.DIMENSION, Nadir.SPACE));
        var solar = Nadir.system(space, SubLevelContainer.getContainer(space));
        var flight = solar.flight;
        int parking = StationKeeping.earthParkingRadius(solar.scale());
        if (tick % 100 == 0) System.out.println("SHOWCASE_STAGE " + stage + " label=" + pc.getLabel());
        if (tick % 200 == 0) {
            var screen = computer.getTerminalState().create();
            for (int line = 0; line < screen.getHeight(); line++) {
                var text = TerminalText.line(screen, line);
                if (!text.isEmpty()) System.out.println("SHOWCASE_DESK " + text);
            }
        }
        if (stage == 0 && "Lab linked".equals(computer.getLabel())) {
            var ground = server.overworld();
            if (ground.getDifficulty() != Difficulty.PEACEFUL || server.getDefaultGameType() != GameType.CREATIVE
                    || !ground.getSharedSpawnPos().equals(new BlockPos(0, -60, 3)))
                throw new IllegalStateException("Incorrect Flight Lab world settings");
            // The label change can reach the server one tick before the refreshed terminal.
            var chinese = TerminalText.line(computer.getTerminalState().create(), 11);
            if (chinese.isEmpty()) return;
            if (!chinese.contains("已连接卫星")) throw new IllegalStateException("Missing Chinese status: " + chinese);
            computer.queueEvent("char", new Object[]{"7"});
            System.out.println("SHOWCASE_LINK_OK");
            stage++;
        } else if (stage == 1 && tick >= 440 && "Lab linked".equals(computer.getLabel())) {
            var screen = computer.getTerminalState().create();
            String engine = TerminalText.line(screen, 13);
            String output = TerminalText.line(screen, 14);
            if (!engine.startsWith("推进器 #") || !output.equals("输出   30%"))
                throw new IllegalStateException("Unexpected pulse display: " + engine + " / " + output);
            System.out.println("SHOWCASE_PULSE " + engine + " " + output);
            var craft = SubLevelContainer.getContainer(space).getSubLevel(flight.id());
            var at = craft.getPlot().getCenterBlock().below();
            var onboard = (AbstractComputerBlockEntity) space.getBlockEntity(at);
            if (!space.players().isEmpty() || onboard.getServerComputer() == null || !onboard.getServerComputer().isOn())
                throw new IllegalStateException("Satellite console stopped while Space was empty");
            System.out.println("SHOWCASE_IDLE_OK tick=" + tick);
            computer.queueEvent("char", new Object[]{"3"});
            stage++;
        } else if (stage == 2 && "Lab photo".equals(computer.getLabel())) {
            checkPrint(server.overworld(), flight);
            computer.queueEvent("char", new Object[]{"1"});
            computer.queueEvent("char", new Object[]{"2"});
            System.out.println("SHOWCASE_PHOTO_OK");
            stage++;
        } else if (stage == 3 && flight.radius() == (int) Math.ceil(parking / 0.9) && flight.eccentricity() == 0.1) {
            computer.queueEvent("char", new Object[]{"8"});
            System.out.println("SHOWCASE_ORBIT_OK");
            stage++;
        } else if (stage == 4 && flight.radius() == parking && flight.eccentricity() == 0) {
            stage++;
            server.saveEverything(false, true, true);
            System.out.println("SHOWCASE_COMPLETE");
            server.halt(false);
        } else return;
        after = tick + 8;
    }

    private static void checkPrint(ServerLevel ground, Satellite flight) {
        var player = FakePlayerFactory.getMinecraft(ground);
        player.setPos(3, -60, 3);
        var printer = new BlockPos(4, -60, 0);
        var state = ground.getBlockState(printer);
        var hit = new BlockHitResult(Vec3.atCenterOf(printer), Direction.SOUTH, printer, false);
        state.useWithoutItem(ground, player, hit);
        var photo = player.getInventory().getItem(0);
        if (!photo.is(PhotoPrint.BLOCK.get().asItem())) throw new IllegalStateException("Printer produced no photo");
        var data = photo.get(DataComponents.CUSTOM_DATA);
        if (!data.copyTag().equals(flight.camera.printable())) throw new IllegalStateException("Wrong exposure");
        var wall = new BlockPos(3, -59, 7);
        var face = new BlockHitResult(Vec3.atCenterOf(wall), Direction.NORTH, wall, false);
        photo.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, face));
        var pos = wall.north();
        var print = ground.getBlockEntity(pos);
        if (!(print instanceof PhotoPrint.Print) || print.getBlockState().getValue(PhotoPrint.FACING) != Direction.NORTH)
            throw new IllegalStateException("Photo placement failed");
        var tag = print.saveWithFullMetadata(ground.registryAccess());
        var restored = BlockEntity.loadStatic(pos, print.getBlockState(), tag, ground.registryAccess());
        var drops = Block.getDrops(print.getBlockState(), ground, pos, restored);
        if (drops.size() != 1 || !data.equals(drops.getFirst().get(DataComponents.CUSTOM_DATA)))
            throw new IllegalStateException("Photo data lost");
        System.out.println("SHOWCASE_PRINT_OK");
    }
}
