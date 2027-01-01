package lvjia.nadir.world.weather;

import lvjia.nadir.universe.Celestial;
import net.minecraft.core.Direction;
import org.joml.Vector3d;

/** A brief local illumination of an existing deck, in its rotating cube frame.
 * The renderer gets only the visible faces frozen at observation time. */
public final class CloudFlash {
    private static final Direction[] FACES = {Direction.SOUTH, Direction.EAST, Direction.NORTH,
            Direction.WEST, Direction.UP, Direction.DOWN};
    private final Face[] faces;

    private CloudFlash(Face[] faces) { this.faces = faces; }

    public record Face(double x, double y, double z, float strength) {
        public double gain(double localX, double localY, double localZ) {
            double dx = x - localX, dy = y - localY, dz = z - localZ;
            double f = Math.max(0, 1 - (dx * dx + dy * dy + dz * dz)
                    / (PlanetWeather.FLASH_RADIUS * PlanetWeather.FLASH_RADIUS));
            return strength * f * f;
        }
    }

    /** Null for a dark face (and no snapshot allocation at all between flashes). */
    public Face face(int index) { return faces[index]; }

    /** The same event viewed by an observer inside the atmosphere; never illuminate a whole planet. */
    public static float local(Celestial body, Direction face, long tick, Vector3d local, float thunder) {
        if (!(thunder > 0)) return 0;
        double r = Math.abs(local.get(local.maxComponent()));
        var active = r < 1 ? null : sample(body, face, tick, thunder);
        return active == null ? 0 : (float) active.gain(local.x / r, local.y / r, local.z / r);
    }

    private static Face sample(Celestial body, Direction face, long tick, float thunder) {
        float strength = thunder * PlanetWeather.flash(body, face, tick);
        if (strength <= 0) return null;
        var c = PlanetWeather.flashCenter(body, face, tick);
        return new Face(c.x, c.y, c.z, strength);
    }

    public static CloudFlash capture(Celestial body, int mask, long tick, float thunder) {
        if (!(thunder > 0)) return null;
        Face[] active = null;
        for (int i = 0; i < FACES.length; i++) {
            if ((mask & 1 << i) == 0) continue;
            var flash = sample(body, FACES[i], tick, thunder);
            if (flash == null) continue;
            if (active == null) active = new Face[FACES.length];
            active[i] = flash;
        }
        return active == null ? null : new CloudFlash(active);
    }
}
