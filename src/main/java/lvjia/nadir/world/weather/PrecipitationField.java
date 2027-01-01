package lvjia.nadir.world.weather;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.EarthTerrain;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

import static lvjia.nadir.world.weather.PlanetWeather.Precipitation;

/** A bounded, body-fixed neighbourhood of fall lines, shared by the display and the shutter.
 * Capturing queries loaded geometry. Animation only reads immutable numbers, never the level. */
public final class PrecipitationField {
    public static final double RANGE = 6;
    private static final double GRID = 1.5, STRIDE = 3.0;
    private static final SurfaceFrame[] FRAMES = SurfaceFrame.values();
    public static final PrecipitationField EMPTY = new PrecipitationField(List.of());
    private final List<Line> lines;

    record Line(SurfaceFrame frame, double east, double south, double floor, double ceiling,
                double phase, Precipitation kind, float intensity) {}

    PrecipitationField(List<Line> lines) { this.lines = List.copyOf(lines); }

    public static int rgb(Precipitation kind) {
        return switch (kind) {
            case RAIN -> 0xa4bfd4;
            case SNOW -> 0xf2f6ff;
            case METHANE -> 0xd8a96c;
            case NONE -> 0;
        };
    }

    public static PrecipitationField capture(Level level, PlanetAtlas surface, Vector3d eye, float partial) {
        if (surface == null || level.getRainLevel(partial) <= 0) return EMPTY;
        Celestial body = surface.planet().type();
        if (body != Celestial.EARTH && body != Celestial.TITAN) return EMPTY;
        double altitude = Math.abs(eye.get(eye.maxComponent())) - surface.planet().side() * .5;
        if (altitude < -EarthTerrain.RELIEF - RANGE || altitude > EarthTerrain.RELIEF + RANGE) return EMPTY;
        List<Line> lines = new ArrayList<>();
        var sample = new Vector3d();
        for (var frame : FRAMES) {
            double east = component(frame.east, eye), south = component(frame.south, eye), h = component(frame.up, eye);
            // Edges can expose two faces, corners three. Never query the far hemisphere.
            if (h <= -RANGE || h + 2 * RANGE < Math.max(Math.abs(east), Math.abs(south))) continue;
            int minU = (int) Math.floor((east - RANGE) / GRID), maxU = (int) Math.floor((east + RANGE) / GRID);
            int minV = (int) Math.floor((south - RANGE) / GRID), maxV = (int) Math.floor((south + RANGE) / GRID);
            for (int i = minU; i <= maxU; i++) for (int j = minV; j <= maxV; j++) {
                int seed = mix(i * 0x1f1f1f1f ^ j * 0x5bd1e995 ^ frame.ordinal() * 0x35ab031);
                double u = (i + .15 + .7 * fraction(seed)) * GRID;
                double v = (j + .15 + .7 * fraction(mix(seed + 1))) * GRID;
                if (Math.hypot(u - east, v - south) >= RANGE) continue;
                // A line belongs only to its own outward face; never extend one through a cube edge.
                double ridge = Math.max(Math.abs(u), Math.abs(v));
                if (h + RANGE <= ridge) continue;
                point(frame, u, Math.max(h, ridge + .01), v, sample);
                var column = PlanetWeather.column(level, surface, sample, partial);
                if (column.up() != frame.up || column.weather().intensity() <= 0 ||
                        column.weather().precipitation() == Precipitation.NONE) continue;
                double floor = Math.max(column.floorRadius(), ridge);
                if (h + RANGE <= floor || h - RANGE >= column.ceilingRadius()) continue;
                lines.add(new Line(frame, u, v, floor, column.ceilingRadius(),
                        fraction(mix(seed + 2)) * STRIDE, column.weather().precipitation(), column.weather().intensity()));
            }
        }
        return lines.isEmpty() ? EMPTY : new PrecipitationField(lines);
    }

    @FunctionalInterface
    public interface DropConsumer {
        void accept(Precipitation kind, double x, double y, double z, Direction up,
                    double halfWidth, double halfLength, float alpha);
    }

    /** Centres and half extents in body-local blocks, clipped at roofs and the source layer.
     * Ticks advance along local gravity even on the underside of a rolling planet. */
    public void visit(Vector3d eye, double gameTick, DropConsumer consumer) {
        if (lines.isEmpty()) return;
        var p = new Vector3d();
        for (Line line : lines) {
            var f = line.frame;
            double u = line.east - component(f.east, eye), v = line.south - component(f.south, eye);
            double d2 = u*u + v*v;
            if (d2 >= RANGE * RANGE) continue;
            double h = component(f.up, eye), reach = Math.sqrt(RANGE * RANGE - d2);
            double low = Math.max(h - reach, line.floor), high = Math.min(h + reach, line.ceiling);
            if (low >= high) continue;
            boolean snow = line.kind == Precipitation.SNOW;
            double speed = snow ? .057 : .43;
            double width = snow ? .047 : .026, length = snow ? .047 : .24;
            // A periodic field in signed radial distance, not a simulation needing tick catch-up.
            double origin = (line.phase - gameTick * speed) % STRIDE;
            double start = origin + STRIDE * Math.ceil((low - length - origin) / STRIDE);
            for (double r = start; r < high + length; r += STRIDE) {
                double bottom = Math.max(low, r - length), top = Math.min(high, r + length);
                if (bottom >= top) continue;
                double mid = (bottom + top) * .5;
                // Smooth the edge of the volume without changing the density while stopped.
                float alpha = line.intensity * (snow ? .88f : .68f) *
                        (float) Math.min(1, (RANGE - Math.sqrt(d2 + (mid-h)*(mid-h))) * .85);
                if (alpha < .012f) continue;
                point(f, line.east, mid, line.south, p);
                consumer.accept(line.kind, p.x, p.y, p.z, f.up, width, (top - bottom) * .5, alpha);
            }
        }
    }

    public boolean empty() { return lines.isEmpty(); }

    private static int mix(int n) {
        n ^= n >>> 16; n *= 0x85ebca6b; n ^= n >>> 13; n *= 0xc2b2ae35;
        return n ^ n >>> 16;
    }
    private static double fraction(int bits) { return (bits >>> 8) * 0x1.0p-24; }

    private static double component(Direction direction, Vector3d v) {
        return direction.getStepX() * v.x + direction.getStepY() * v.y + direction.getStepZ() * v.z;
    }

    private static void point(SurfaceFrame frame, double east, double h, double south, Vector3d out) {
        var e = frame.east; var n = frame.up; var s = frame.south;
        out.set(e.getStepX()*east + n.getStepX()*h + s.getStepX()*south,
                e.getStepY()*east + n.getStepY()*h + s.getStepY()*south,
                e.getStepZ()*east + n.getStepZ()*h + s.getStepZ()*south);
    }
}
