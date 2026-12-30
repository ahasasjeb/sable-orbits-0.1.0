package dev.sableorbits.lab;

import dev.sableorbits.thruster.ThrusterEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;

/** Exercise the released demo programs in two real CC computers on different dimensions. */
public final class ShowcaseTest {
    public static void run(GameTestHelper h, ServerLevel space, BlockPos anchor) {
        var base = h.absolutePos(new BlockPos(5, 8, 5));
        ShowcaseLab.Stations stations;
        try {
            stations = ShowcaseLab.install(h.getLevel(), base, space, anchor);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        var engine = (ThrusterEntity) h.getLevel().getBlockEntity(base.above(2).east());
        h.runAfterDelay(100, () -> stations.ground().queueEvent("char", new Object[]{"1"}));
        h.runAfterDelay(150, () -> stations.ground().queueEvent("char", new Object[]{"7"}));
        h.runAfterDelay(163, () -> h.assertTrue(engine.output() == 30, "Demo pulse did not run"));
        h.runAfterDelay(210, () -> {
            System.out.println("FLIGHT_LAB onboard=" + stations.flight().getLabel()
                    + " ground=" + stations.ground().getLabel() + " output=" + engine.output());
            h.assertTrue("Lab satellite".equals(stations.flight().getLabel()), "Demo satellite did not start");
            h.assertTrue("Lab linked".equals(stations.ground().getLabel()), "Demo status request failed");
            h.assertTrue(engine.output() == 0, "Demo pulse did not stop");
        });
    }
}
