package lvjia.nadir.satellite;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpacecraftTest {
    @Test void metersOnlyDeliveredPropulsionIncludingPartialBurns() {
        var power = new PowerBus();
        power.restore(20);
        assertEquals(1, power.supply(4));     // attitude
        assertTrue(power.spend(3));           // command
        power.sample(0, 0, 0, true, true);
        power.sample(4, 0, 0, true, true);   // 0.3 J avionics
        assertEquals(0, power.propulsionConsumed);
        assertEquals(1, power.supplyThrust(10));
        assertEquals(6, power.propulsionConsumed, 1e-12);
        assertEquals(6.7 / 12, power.supplyThrust(20), 1e-12);
        assertEquals(12.7, power.propulsionConsumed, 1e-12);
        assertEquals(20, power.consumed, 1e-12);
        for (double impulse : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, 10})
            assertEquals(0, power.supplyThrust(impulse));
        assertEquals(12.7, power.propulsionConsumed, 1e-12);
    }

    @Test void eclipseAndBrownout() {
        var power = new PowerBus();
        power.restore(50);
        power.sample(4, 2, 1, false, true);
        power.sample(8, 2, 1, false, true);
        assertEquals(85.7, power.charge, 1e-9);
        power.sample(8, 2, 1, false, true);
        assertEquals(85.7, power.charge, 1e-9);
        assertTrue(power.spend(5.4));
        power.sample(12, 2, 1, true, true);
        assertEquals(0, power.generated);
        assertEquals(28.5, power.draw, 1e-9);
        assertEquals(80, power.charge, 1e-9);
        assertFalse(power.spend(81));
        assertEquals(0.5, power.supply(160), 1e-9);
        assertEquals(0, power.supply(1));
        power.sample(10000, 1, 1, false, false);
        assertEquals(18, power.charge);
        power.restore(Double.NaN);
        assertEquals(0, power.charge);
        assertFalse(power.spend(-1));
    }

    @Test void shortestPoweredRelayAvoidsOpaquePlanet() {
        var a = new Vector3d(-20, 0, 0);
        var b = new Vector3d(20, 0, 0);
        var relay = new RadioPath.Node(new Vector3d(0, 30, 0), new PowerBus());
        var nodes = List.of(relay);
        java.util.function.BiPredicate<Vector3d, Vector3d> visible = (x, y) -> x.y > 0 || y.y > 0;
        assertNull(RadioPath.find(a, b, List::of, 1, visible));
        assertEquals(List.of(relay.power()), RadioPath.find(a, b, () -> nodes, 1, visible));
        relay.power().restore(0.5);
        assertNull(RadioPath.find(a, b, () -> nodes, 1, visible));
        assertEquals(List.of(), RadioPath.find(a, b, () -> nodes, 1, (x, y) -> true));
    }

    @Test void relayEnumerationIsLazyAndShortestPathPreservesOrder() {
        var source = new Vector3d();
        var target = new Vector3d(1, 0, 0);
        assertEquals(List.of(), RadioPath.find(source, target, () -> fail("direct"), 1, (x, y) -> true));
        target.x = 8 * RadioPath.RANGE;
        assertNull(RadioPath.find(source, target, () -> fail("out of range"), 1, (x, y) -> true));
        var first = new RadioPath.Node(new Vector3d(RadioPath.RANGE, 0, 0), new PowerBus());
        var last = new RadioPath.Node(new Vector3d(2 * RadioPath.RANGE, 0, 0), new PowerBus());
        target.x = 3 * RadioPath.RANGE;
        assertEquals(List.of(first.power(), last.power()), RadioPath.find(source, target,
                () -> List.of(last, first), 1, (x, y) -> true));
    }

    @Test void repeaterRangeHasFiniteHopBudget() {
        var nodes = new java.util.ArrayList<RadioPath.Node>();
        for (int i = 1; i <= 7; i++)
            nodes.add(new RadioPath.Node(new Vector3d(i * RadioPath.RANGE, 0, 0), new PowerBus()));
        var from = new Vector3d();
        var to = new Vector3d(7 * RadioPath.RANGE, 0, 0);
        assertEquals(6, RadioPath.find(from, to, () -> nodes, 1, (x, y) -> true).size());
        assertNull(RadioPath.find(from, to.add(1, 0, 0), () -> nodes, 1, (x, y) -> true));
    }
}
