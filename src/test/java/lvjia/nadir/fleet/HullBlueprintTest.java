package lvjia.nadir.fleet;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

final class HullBlueprintTest {
    private record P(int x, int y, int z) {
        P move(int[] v) { return new P(x + v[0], y + v[1], z + v[2]); }
        P add(int dx, int dy, int dz) { return new P(x + dx, y + dy, z + dz); }
    }
    private static P pos(HullBlueprint.Cell cell) { return new P(cell.x(), cell.y(), cell.z()); }
    private static final int[][] FACES = {{0,-1,0},{0,1,0},{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
    private static final int[][] FLAT = {{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};
    private static final String[] NAMES = {"scout", "courier", "freighter"};

    private static Set<P> flood(P from, int[][] directions, Predicate<P> pass) {
        Set<P> found = new HashSet<>();
        var work = new ArrayDeque<P>();
        found.add(from);
        work.add(from);
        while (!work.isEmpty()) {
            P here = work.remove();
            for (var d : directions) {
                var n = here.move(d);
                if (!found.contains(n) && pass.test(n)) {
                    assertTrue(found.size() < 2048, "Unbounded hull flood from " + from);
                    found.add(n);
                    work.add(n);
                }
            }
        }
        return found;
    }

    private static Map<P,Character> read(HullBlueprint p) {
        var grid = new HashMap<P,Character>();
        for (var cell : p.cells) assertNull(grid.put(pos(cell), cell.part()));
        return grid;
    }

    @Test void everyVoxelIsAttachedAndAllSixDrivePortsAreUnobstructed() {
        for (int i = 0; i < NAMES.length; i++) {
            var p = HullBlueprint.read(NAMES[i]);
            var g = read(p);
            P console = pos(p.fixture('C'));
            assertEquals(new P(0,0,0), console);
            assertEquals(g.keySet(), flood(console, FACES, g::containsKey), NAMES[i] + " detached voxels");
            int w = new int[]{3,4,5}[i], l = new int[]{4,6,7}[i], roof = i == 0 ? 2 : 3;
            P[] ports = {new P(1,-3,2),new P(1,roof+2,2),new P(-1,0,-l-2),new P(-1,0,l+2),
                         new P(-w-2,0,1),new P(w+2,0,1)};
            for (int d = 0; d < FACES.length; d++) {
                P at = pos(p.fixture(HullBlueprint.PORTS.charAt(d)));
                assertEquals(ports[d], at, "Existing ships' drive ports must still resolve");
                for (int j = 0; j < 3; j++) {
                    at = at.move(FACES[d]);
                    assertFalse(g.containsKey(at), NAMES[i] + " obstructed nozzle");
                }
            }
            assertEquals(new P(-1,0,2), pos(p.fixture('K')));
        }
    }

    @Test void thereIsAStandingRouteFromTheHatchToTheConsoleFuelAndGreenhouse() {
        for (int i = 0; i < NAMES.length; i++) {
            var p = HullBlueprint.read(NAMES[i]);
            var g = read(p);
            P hatch = pos(p.fixture('H'));
            assertEquals(hatch.add(0,1,0), pos(p.fixture('h')));
            Set<P> aisle = flood(hatch.add(0,0,-1), FLAT,
                    n -> !g.containsKey(n) && !g.containsKey(n.add(0,1,0)));
            for (char fixture : "CKG".toCharArray()) {
                P f = pos(p.fixture(fixture));
                if (fixture == 'G') assertTrue(aisle.contains(f.add(0,1,0)), "Blocked gravity outlet " + NAMES[i]);
                else assertTrue(aisle.stream().anyMatch(n -> Math.abs(n.x-f.x) + Math.abs(n.z-f.z) == 1),
                        NAMES[i] + " inaccessible " + fixture);
            }
            assertEquals(new int[]{1,2,4}[i], p.seats.size());
            var water = p.cells.stream().filter(c -> c.part() == 'w').findFirst().orElseThrow();
            var field = p.cells.stream().filter(c -> c.part() == 'f').toList();
            assertEquals(new int[]{2,6,9}[i], field.size());
            for (var f : field) {
                assertTrue(Math.abs(water.x()-f.x()) <= 4 && Math.abs(water.z()-f.z()) <= 4);
                assertEquals('k', g.get(pos(f).add(0,-1,0)));
                assertTrue("123".indexOf(g.get(pos(f).add(0,1,0))) >= 0);
                assertFalse(g.containsKey(pos(f).add(0,2,0)), "Greenhouse headroom");
            }
            if (i == 0) {
                assertEquals('M', g.get(new P(0,-1,0)));
                assertFalse(g.containsKey(new P(0,-2,0)), "Survey lens must not point into its own belly");
            }
        }
    }

    @Test void allThreeSilhouettesRemainWithinTheirLaunchAndFormationEnvelope() {
        for (String name : NAMES) {
            var p = HullBlueprint.read(name);
            assertTrue(p.minX >= -10 && p.maxX <= 10 && p.minZ >= -10 && p.maxZ <= 10);
            assertTrue(p.cells.size() < 600, "Unbounded decorative mass");
            assertTrue(p.cells.stream().allMatch(c -> c.y() >= -4 && c.y() <= 6));
        }
    }
}
