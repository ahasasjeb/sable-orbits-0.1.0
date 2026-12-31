package lvjia.nadir.fleet;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Small, read-once voxel decks. Rows advance south, columns east; dots place nothing. */
final class HullBlueprint {
    record Cell(int x, int y, int z, char part) {}
    private record Position(int x, int y, int z) {}
    // Only these fixtures have one mandatory location per hull. J is a pump behind one nozzle.
    static final String PORTS = "DUNSWE";
    private static final String FIXTURES = PORTS + "CGKPHh";
    private static final String PARTS = FIXTURES + "Jqipakbgr*edtMsmcjnlvuABLfw123";
    final List<Cell> cells;
    final List<Cell> seats;
    private final Map<Character, Cell> fixtures;
    final int minX, maxX, minZ, maxZ;

    private HullBlueprint(List<Cell> cells) {
        this.cells = List.copyOf(cells);
        Map<Character, Cell> fixed = new HashMap<>();
        List<Cell> crew = new ArrayList<>();
        var pumps = new HashSet<Position>();
        int x0 = 0, x1 = 0, z0 = 0, z1 = 0;
        for (Cell c : cells) {
            if (FIXTURES.indexOf(c.part) >= 0 && fixed.put(c.part, c) != null)
                throw new IllegalArgumentException("Repeated fixture " + c.part);
            if (c.part == 's') crew.add(c);
            if (c.part == 'J') pumps.add(new Position(c.x, c.y, c.z));
            x0 = Math.min(x0, c.x); x1 = Math.max(x1, c.x);
            z0 = Math.min(z0, c.z); z1 = Math.max(z1, c.z);
        }
        for (char key : FIXTURES.toCharArray())
            if (!fixed.containsKey(key)) throw new IllegalArgumentException("Missing fixture " + key);
        for (char key : PORTS.toCharArray()) {
            Cell c = fixed.get(key);
            var behind = new Position(c.x + (key == 'E' ? -1 : key == 'W' ? 1 : 0),
                    c.y + (key == 'U' ? -1 : key == 'D' ? 1 : 0),
                    c.z + (key == 'S' ? -1 : key == 'N' ? 1 : 0));
            if (!pumps.remove(behind)) throw new IllegalArgumentException("No pump behind " + key);
        }
        if (!pumps.isEmpty()) throw new IllegalArgumentException("Unconnected pump");
        fixtures = Map.copyOf(fixed);
        crew.addFirst(fixed.get('P')); // the cartographer at the working navigation console
        seats = List.copyOf(crew);
        minX = x0; maxX = x1; minZ = z0; maxZ = z1;
    }

    Cell fixture(char part) {
        return fixtures.get(part);
    }

    static HullBlueprint read(String name) {
        String path = "/lvjia/nadir/fleet/" + name + ".hull";
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                HullBlueprint.class.getResourceAsStream(path), path), StandardCharsets.US_ASCII))) {
            List<Cell> cells = new ArrayList<>();
            int x0 = 0, y = Integer.MIN_VALUE, z = 0;
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith(";")) continue;
                if (line.startsWith("@ ")) {
                    String[] xyz = line.substring(2).trim().split("\\s+");
                    if (xyz.length != 3) throw new IllegalArgumentException("Expected @ y x0 z0");
                    int nextY = Integer.parseInt(xyz[0]);
                    if (nextY <= y) throw new IllegalArgumentException("Decks must be ordered bottom to top");
                    y = nextY;
                    x0 = Integer.parseInt(xyz[1]);
                    z = Integer.parseInt(xyz[2]);
                    continue;
                }
                if (y == Integer.MIN_VALUE) throw new IllegalArgumentException("Missing deck header");
                for (int i = 0; i < line.length(); i++) {
                    char part = line.charAt(i);
                    if (part == '.') continue;
                    if (PARTS.indexOf(part) < 0) throw new IllegalArgumentException("Unknown block '" + part + "'");
                    cells.add(new Cell(x0 + i, y, z, part));
                }
                z++;
            }
            return new HullBlueprint(cells);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Invalid bundled hull " + path, e);
        }
    }
}
