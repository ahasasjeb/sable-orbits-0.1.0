package lvjia.nadir.universe;

import org.joml.Vector3d;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Hoffleit & Warren, Bright Star Catalogue (1991), NASA HEASARC BSC5P. See tools/sky.mjs. */
public final class StarCatalog {
    public record Star(int hr, double x, double y, double z, double magnitude, int red, int green, int blue) {}

    public static final List<Star> STARS = load();

    private StarCatalog() {}

    private static List<Star> load() {
        // The CC ROM and both renderers use the same magnitude-sorted catalogue.
        var stream = StarCatalog.class.getResourceAsStream("/data/computercraft/lua/rom/orbits/bsc5.csv");
        var stars = new ArrayList<Star>();
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.US_ASCII))) {
            reader.readLine();
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(",", -1);
                int hr = Integer.parseInt(fields[0]);
                double ra = Math.toRadians(Double.parseDouble(fields[1]));
                double dec = Math.toRadians(Double.parseDouble(fields[2]));
                double mag = Double.parseDouble(fields[3]);
                double bv = fields[4].isEmpty() ? 0.45 : Double.parseDouble(fields[4]);
                // Swap astronomical Y,Z before the turn, as in OrbitMath.Spin.
                var ray = new Vector3d(Math.cos(dec) * Math.cos(ra), Math.sin(dec), Math.cos(dec) * Math.sin(ra))
                        .rotateX(OrbitMath.OBLIQUITY);
                // Logarithmic display response. Green is the integrated V-band signal
                // before the camera spreads the light across neighbouring pixels.
                int green = Math.max(20, (int) Math.round(292 - 38 * mag));
                double tint = Math.clamp(bv - 0.45, -0.8, 1.5);
                int red = (int) Math.round(green * (1 + 0.24 * tint));
                int blue = (int) Math.round(green * (1 - 0.36 * tint));
                stars.add(new Star(hr, ray.x, ray.y, ray.z, mag, red, green, blue));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read BSC5 star catalogue", e);
        }
        return List.copyOf(stars);
    }
}
