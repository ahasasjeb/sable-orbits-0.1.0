package lvjia.nadir.world;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.world.weather.CloudFlash;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static lvjia.nadir.universe.Celestial.*;

/** Weather in the rotating body frame. Each layer has its own altitude and
 * zonal wind. The terrain preset stretches cloud heights to clear the relief. */
public record CloudLayer(int row, double blocks, double km, int periodTicks, float opacity) {
    private static final Map<Celestial, List<CloudLayer>> LAYERS = Map.of(
            EARTH, List.of(new CloudLayer(-1, EarthClouds.HEIGHT, 10, EarthClouds.PERIOD, .8f)),
            VENUS, List.of(new CloudLayer(0, 2, 55, -96000, .94f),
                    new CloudLayer(7, 3.5, 70, -70000, .5f)),
            MARS, List.of(new CloudLayer(1, 1.4, 25, 28000, .56f)),
            TITAN, List.of(new CloudLayer(2, 1.5, 60, 50000, .84f),
                    new CloudLayer(7, 3, 135, 28000, .33f)),
            JUPITER, giant(JUPITER, 3, 42000, 35, .42f),
            SATURN, giant(SATURN, 4, 31000, 75, .28f),
            URANUS, giant(URANUS, 5, -55000, 36, .16f),
            NEPTUNE, giant(NEPTUNE, 6, 24000, 25, .65f)
    );

    private static List<CloudLayer> giant(Celestial body, int row, int period, double scale, float wisps) {
        int sulfides = body == JUPITER || body == SATURN ? 8 : 9;
        double waterDepth = Atmosphere.cloudDepth(body, Atmosphere.Layer.WATER_CLOUD);
        double sulfideDepth = Atmosphere.cloudDepth(body, Atmosphere.Layer.SULFIDE_CLOUD);
        return List.of(new CloudLayer(10, -waterDepth, -2 * scale, period * 2, 1),
                new CloudLayer(sulfides, -sulfideDepth, -scale, -period, 1),
                new CloudLayer(row, 0, 0, period, 1),
                new CloudLayer(7, 2.4, scale, period / 3, wisps));
    }

    public static List<CloudLayer> of(Celestial body) {
        return LAYERS.getOrDefault(body, List.of());
    }

    /** Direct view of astronomical sources above a permanent deck, not the light
     * scattered by the atmosphere itself. Altitude is in that preset's blocks. */
    public static double directSky(Celestial body, boolean terrain, double altitude) {
        if (body != VENUS && !Atmosphere.giant(body)) return 1;
        double base = body == VENUS ? of(body).getFirst().radius(0, terrain) : 0;
        double thickness = terrain ? 1 : 10 / OrbitMath.KM_PER_BLOCK;
        double t = Math.clamp((altitude - base) / thickness, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public double radius(double half, boolean terrain) {
        return half + (terrain ? blocks : km / OrbitMath.KM_PER_BLOCK);
    }

    /** A snapshot is also used by the camera worker, which never reads live time. */
    public record View(int row, double radius, float phase, float opacity, int faces, EarthClouds earth,
                       CloudFlash storm) {}

    public static List<View> visible(Celestial body, boolean terrain, Vector3d eye, double tick) {
        return visible(body, terrain, eye, tick, 0);
    }

    public static List<View> visible(Celestial body, boolean terrain, Vector3d eye, double tick, float thunder) {
        var layers = of(body);
        if (layers.isEmpty()) return List.of();
        double half = (terrain ? body.width() : body.side) * .5;
        double distance = Math.abs(eye.get(eye.maxComponent()));
        var result = new ArrayList<View>(layers.size());
        // Outside, stop at the first opaque deck. Inside, draw the exits
        // through the upper translucent layers from farthest to nearest.
        for (var layer : layers.reversed()) {
            double radius = layer.radius(half, terrain);
            double altitude = distance - radius;
            float alpha = layer.opacity;
            if (alpha == 1) {
                if (altitude <= 0) continue;
                if (terrain) alpha *= (float) Math.min(1, altitude);
            } else if (terrain && Atmosphere.giant(body) && altitude < 0) {
                alpha *= (float) Math.clamp(1 + altitude / 10, 0, 1);
                if (alpha == 0) continue;
            }
            int faces = altitude > 0 ? facing(eye, radius) : 0x3f;
            float phase = (float) ((tick % layer.periodTicks) / layer.periodTicks);
            // An intracloud flash illuminates the main giant deck; neither the
            // upper veil nor the deep layers acquire an independent light source.
            var storm = layer.row >= 3 && layer.row <= 6
                    ? CloudFlash.capture(body, faces, (long) Math.floor(tick), thunder) : null;
            var view = new View(layer.row, radius, phase, alpha, faces, body == EARTH ? EarthClouds.snapshot() : null, storm);
            if (altitude > 0) result.addFirst(view);
            else result.add(view);
            if (alpha == 1) break;
        }
        return result;
    }

    public static int facing(Vector3d eye, double radius) {
        int faces = 0;
        if (eye.z > radius) faces |= 1;
        if (eye.x > radius) faces |= 2;
        if (eye.z < -radius) faces |= 4;
        if (eye.x < -radius) faces |= 8;
        if (eye.y > radius) faces |= 16;
        if (eye.y < -radius) faces |= 32;
        return faces;
    }
}
