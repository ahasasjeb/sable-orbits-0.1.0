package lvjia.nadir.lab;

import lvjia.nadir.thruster.ThrusterEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;

/** Exercise the released demo programs in two real CC computers on different dimensions. */
public final class ShowcaseTest {
    public static void run(GameTestHelper h, ServerLevel space, BlockPos anchor, Runnable complete) {
        var base = h.absolutePos(new BlockPos(5, 8, 5));
        ShowcaseLab.Stations stations;
        try {
            stations = ShowcaseLab.install(h.getLevel(), base, space, anchor);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        var engine = (ThrusterEntity) h.getLevel().getBlockEntity(base.above(2).east());
        // Key 7 cancels the pending status request. Wait for the real radio
        // reply before testing the pulse, even if CC boots under render load.
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue("Lab satellite".equals(stations.flight().getLabel()),
                        "Demo satellite did not start"))
                .thenWaitUntil(() -> {
                    if ("Lab linked".equals(stations.ground().getLabel())) return;
                    if (h.getTick() % 100 == 0) stations.ground().queueEvent("char", new Object[]{"1"});
                    h.fail("Waiting for demo status reply");
                })
                .thenExecute(() -> stations.ground().queueEvent("char", new Object[]{"7"}))
                .thenWaitUntil(() -> h.assertTrue(engine.output() == 30, "Demo pulse did not run"))
                .thenExecuteAfter(22, () -> {
                    h.assertTrue(engine.output() == 0, "Demo pulse did not stop");
                    System.out.println("FLIGHT_LAB linked, 30% pulse and stop verified");
                    complete.run();
                });
    }
}
