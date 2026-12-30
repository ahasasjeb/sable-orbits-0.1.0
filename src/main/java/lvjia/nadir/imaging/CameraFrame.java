package lvjia.nadir.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/** Software camera, independent of client render distance, the GPU and live level state. */
public final class CameraFrame {
    public enum Band { OPTICAL, INFRARED, ULTRAVIOLET, DEPTH }
    /** Environment sampled with the pose, never obtained by the worker from a live world.
     * Ordinary dimensions use biome colour and daylight; the custom space atlas is unchanged.
     */
    public record Background(boolean space, int zenith, int horizon, int nadir, double ambient,
                             double diffuse, boolean daylightDiscs) {
        public static final Background SPACE = new Background(true, 0, 0, 0, .25, .75, false);
    }

    // Face order: front (+Z), right (+X), back (-Z), left (-X), top (+Y), bottom (-Y).
    public static final int ALL_FACES = 0x3f;

    /** Geometry in the immutable exposure. Opacity applies to each visible surface.
     * Thermal emission is a separate game-only infrared signal, never a star/UV/optical flag.
     */
    public record Cube(Vector3d center, Quaterniond rotation, Vector3d half, int row, int tint,
                       boolean star, float opacity, int faces, float thermal) {
        public Cube(Vector3d center, Quaterniond rotation, Vector3d half, int row, int tint, boolean star) {
            this(center, rotation, half, row, tint, star, 1, ALL_FACES);
        }

        public Cube(Vector3d center, Quaterniond rotation, Vector3d half, int row, int tint, boolean star, float opacity) {
            this(center, rotation, half, row, tint, star, opacity, ALL_FACES);
        }

        public Cube(Vector3d center, Quaterniond rotation, Vector3d half, int row, int tint, boolean star,
                    float opacity, int faces) {
            this(center, rotation, half, row, tint, star, opacity, faces, star ? 1 : 0);
        }

        public Cube {
            if (!(opacity >= 0 && opacity <= 1) || (faces & ~ALL_FACES) != 0 || !(thermal >= 0 && thermal <= 1))
                throw new IllegalArgumentException("Invalid camera surface");
        }
    }
    record Photo(byte[] png, List<String> preview, byte[] print, int[] rowOffsets) {
        Photo(byte[] png, List<String> preview, byte[] print) { this(png, preview, print, new int[0]); }
    }
    static final int PRINT_WIDTH = 160, PRINT_HEIGHT = 90;
    static final int PRINT_BYTES = PRINT_WIDTH * PRINT_HEIGHT * 3;
    private static final int STRIPE = 64;
    private static final int[] PALETTE = {
            0xf0f0f0, 0xf2b233, 0xe57fd8, 0x99b2f2, 0xdede6c, 0x7fcc19, 0xf2b2cc, 0x4c4c4c,
            0x999999, 0x4c99b2, 0xb266e5, 0x3366cc, 0x7f664c, 0x57a64e, 0xcc4c4c, 0x111111
    };
    // Same face order and UV convention as SpaceRenderer.
    private static final int[][] CORNERS = {
            {6, 7, 5, 4}, {7, 3, 1, 5}, {3, 2, 0, 1}, {2, 6, 4, 0}, {2, 3, 7, 6}, {4, 5, 1, 0}
    };

    private record Texture(int[] rgb, int side) {
        static Texture read(String name) {
            try (var stream = CameraFrame.class.getResourceAsStream("/assets/sable_orbits/textures/space/" + name + ".png")) {
                var image = ImageIO.read(stream);
                int w = image.getWidth();
                return new Texture(image.getRGB(0, 0, w, image.getHeight(), null, 0, w), w / 6);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        int sample(int face, int row, double u, double v) {
            return rgb[(row * side + (int) (v * side)) * side * 6 + face * side + (int) (u * side)];
        }
    }

    // First loaded by the camera worker.
    private static final class Atlas {
        static final Texture BODIES = Texture.read("surfaces"), SKY = Texture.read("milky_way");
    }

    final Band band;
    final int width, height;
    final double fov;
    private final double focal, slopeX, slopeY, planeX, planeY;
    private final Vector3d eye, sun, skySun;
    private final Background background;
    private final Quaterniond view;
    volatile int progress;

    CameraFrame(Band band, int width, int height, double fov, Vector3d eye, Quaterniond orientation, Vector3d sun) {
        this(band, width, height, fov, eye, orientation, sun, Background.SPACE);
    }

    CameraFrame(Band band, int width, int height, double fov, Vector3d eye, Quaterniond orientation, Vector3d sun,
                Background background) {
        if (width < 1 || height < 1 || width > 6144 || height > 3456 || !(fov >= 1 && fov <= 150))
            throw new IllegalArgumentException("Expected 1..6144 x 1..3456 and horizontal FOV 1..150 degrees");
        this.band = band;
        this.width = width;
        this.height = height;
        this.fov = fov;
        this.eye = new Vector3d(eye);
        this.sun = new Vector3d(sun);
        this.background = background;
        skySun = new Vector3d(sun).sub(eye);
        if (skySun.lengthSquared() > 0) skySun.normalize();
        view = new Quaterniond(orientation).normalize().conjugate();
        focal = width * 0.5 / Math.tan(Math.toRadians(fov / 2));
        slopeX = width * 0.5 / focal;
        slopeY = height * 0.5 / focal;
        planeX = Math.hypot(1, slopeX);
        planeY = Math.hypot(1, slopeY);
    }

    private static Map<String, Double> xyz(Vector3d v) {
        return Map.of("x", v.x, "y", v.y, "z", v.z);
    }

    Map<String, Double> eye() { return xyz(eye); }
    Map<String, Double> forward() { return xyz(view.transformInverse(new Vector3d(0, 0, -1))); }
    Map<String, Double> up() { return xyz(view.transformInverse(new Vector3d(0, 1, 0))); }
    Map<String, Double> right() { return xyz(view.transformInverse(new Vector3d(1, 0, 0))); }

    boolean centered(Vector3d point) {
        var local = view.transform(point.sub(eye, new Vector3d()));
        return local.z < -0.001 && Math.abs(local.x) <= -local.z * slopeX * 0.1
                && Math.abs(local.y) <= -local.z * slopeY * 0.1;
    }

    private record PixelRays(double[] x, double[] y) {}

    // Preserve the original per-pixel division exactly, but do it once per axis
    // and exposure. The arrays are local to rendering; albums keep no ray cache.
    private PixelRays pixelRays() {
        var x = new double[width];
        var y = new double[height];
        for (int i = 0; i < width; i++) x[i] = (i + .5 - width * .5) / focal;
        for (int i = 0; i < height; i++) y[i] = (height * .5 - i - .5) / focal;
        return new PixelRays(x, y);
    }

    private static final class StripeFaces {
        final List<Face> opaque = new ArrayList<>();
        final List<Face> transparent = new ArrayList<>();
    }

    Photo render(List<Cube> scene) throws IOException {
        var stripes = new StripeFaces[(height + STRIPE - 1) / STRIPE];
        Arrays.setAll(stripes, ignored -> new StripeFaces());
        int count = 0;
        for (var cube : scene) {
            if ((count++ & 255) == 0) checkInterrupted();
            add(stripes, cube);
        }
        var rays = pixelRays();
        int[] rgb = new int[width * STRIPE];
        float[] depth = new float[width * STRIPE];
        TransparentSamples samples = null;
        var preview = new ArrayList<String>();
        byte[] print = new byte[PRINT_BYTES];
        try (var output = new PngWriter(width, height)) {
            for (int y = 0; y < height; y += STRIPE) {
                checkInterrupted();
                int end = Math.min(height, y + STRIPE);
                int size = width * (end - y);
                if (band != Band.OPTICAL) Arrays.fill(rgb, 0, size, 0);
                Arrays.fill(depth, 0, size, Float.POSITIVE_INFINITY);
                var stripe = stripes[y / STRIPE];
                count = 0;
                for (var face : stripe.opaque) {
                    if ((count++ & 255) == 0) checkInterrupted();
                    face.draw(y, 0, y, width, end, rgb, depth, null, rays);
                }
                if (band == Band.OPTICAL) sky(y, rgb, depth);
                if (!stripe.transparent.isEmpty()) {
                    if (samples == null) samples = new TransparentSamples(size);
                    transparency(stripe.transparent, y, 0, y, width, end, rgb, depth, samples, rays);
                }
                for (int row = 0; y + row < end; row++) output.writeRow(rgb, row * width);
                preview(rgb, y, preview);
                samplePrint(rgb, y, print);
                progress = Math.min(99, (y + STRIPE) * 100 / height);
            }
            return new Photo(output.finish(), List.copyOf(preview), print, output.rowOffsets());
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Camera stopped");
    }

    private void transparency(List<Face> faces, int stripe, int left, int top, int right, int bottom,
                              int[] pixels, float[] depth, TransparentSamples samples, PixelRays rays) throws IOException {
        checkInterrupted();
        samples.reset(stripe, left, top, right, bottom);
        int count = 0;
        for (var face : faces) {
            if ((count++ & 255) == 0) checkInterrupted();
            if (face.draw(stripe, left, top, right, bottom, pixels, depth, samples, rays)) continue;

            // Too many transparent hits for one region. Subdivide and redo it
            // without losing any layer or allocating an unbounded fragment buffer.
            if (right - left > 1 && (right - left >= bottom - top || bottom - top == 1)) {
                int middle = left + (right - left) / 2;
                transparency(faces, stripe, left, top, middle, bottom, pixels, depth, samples, rays);
                transparency(faces, stripe, middle, top, right, bottom, pixels, depth, samples, rays);
            } else if (bottom - top > 1) {
                int middle = top + (bottom - top) / 2;
                transparency(faces, stripe, left, top, right, middle, pixels, depth, samples, rays);
                transparency(faces, stripe, left, middle, right, bottom, pixels, depth, samples, rays);
            } else {
                throw new IOException("Camera pixel has too many transparent surfaces");
            }
            return;
        }
        samples.composite(stripe, left, top, right, bottom, pixels);
    }

    /** A bounded A-buffer for transparency, reused by every stripe and subregion. */
    private final class TransparentSamples {
        private static final int MAX_SAMPLES = 1 << 20;
        private final int[] heads;
        private float[] distances = new float[4096], alphas = new float[4096];
        private int[] colours = new int[4096], next = new int[4096];
        private long[] ordered = new long[16];
        private int size;

        TransparentSamples(int stripeSize) {
            heads = new int[stripeSize];
        }

        void reset(int stripe, int left, int top, int right, int bottom) {
            size = 0;
            for (int y = top; y < bottom; y++) {
                int start = (y - stripe) * width;
                Arrays.fill(heads, start + left, start + right, -1);
            }
        }

        boolean add(int pixel, float distance, int colour, float alpha) {
            if (size == MAX_SAMPLES) return false;
            if (size == distances.length) {
                int capacity = Math.min(MAX_SAMPLES, size * 2);
                distances = Arrays.copyOf(distances, capacity);
                alphas = Arrays.copyOf(alphas, capacity);
                colours = Arrays.copyOf(colours, capacity);
                next = Arrays.copyOf(next, capacity);
            }
            distances[size] = distance;
            alphas[size] = alpha;
            colours[size] = colour;
            next[size] = heads[pixel];
            heads[pixel] = size++;
            return true;
        }

        void composite(int stripe, int left, int top, int right, int bottom, int[] pixels) throws InterruptedIOException {
            for (int y = top; y < bottom; y++) {
                checkInterrupted();
                int row = (y - stripe) * width;
                for (int x = left; x < right; x++) {
                    int pixel = row + x;
                    if (heads[pixel] < 0) continue;
                    int count = 0;
                    for (int i = heads[pixel]; i >= 0; i = next[i]) {
                        if (count == ordered.length) ordered = Arrays.copyOf(ordered, Math.min(MAX_SAMPLES, count * 2));
                        // All distances are positive: floating-point bits preserve
                        // their order. Indices retain the associated colour and alpha.
                        ordered[count++] = (long) Float.floatToRawIntBits(distances[i]) << 32 | (long) i;
                    }
                    if (count > 1) Arrays.sort(ordered, 0, count);

                    float remaining = 1, red = 0, green = 0, blue = 0;
                    for (int j = 0; j < count && remaining > 0; j++) {
                        int i = (int) ordered[j];
                        int colour = colours[i];
                        float weight = remaining * alphas[i];
                        red += weight * (colour >> 16 & 255);
                        green += weight * (colour >> 8 & 255);
                        blue += weight * (colour & 255);
                        remaining *= 1 - alphas[i];
                    }
                    int background = pixels[pixel];
                    red += remaining * (background >> 16 & 255);
                    green += remaining * (background >> 8 & 255);
                    blue += remaining * (background & 255);
                    pixels[pixel] = Math.clamp(Math.round(red), 0, 255) << 16
                            | Math.clamp(Math.round(green), 0, 255) << 8
                            | Math.clamp(Math.round(blue), 0, 255);
                }
            }
        }
    }

    // The old sky cube crossed the near plane on four sides, each scanning the entire
    // image. Sample only uncovered pixels, choosing one cube face by dominant axis.
    private void sky(int stripe, int[] pixels, float[] depth) {
        var world = new Quaterniond(view).conjugate();
        var right = world.transform(new Vector3d(1, 0, 0));
        var ray = new Vector3d();
        for (int y = stripe; y < Math.min(height, stripe + STRIPE); y++) {
            world.transform(ray.set(0.5 - width * 0.5, height * 0.5 - y - 0.5, -focal));
            int k = (y - stripe) * width;
            for (int x = 0; x < width; x++, k++) {
                if (depth[k] == Float.POSITIVE_INFINITY)
                    pixels[k] = background.space ? skyColor(ray.x + right.x * x, ray.y + right.y * x, ray.z + right.z * x)
                            : atmosphere(ray.x + right.x * x, ray.y + right.y * x, ray.z + right.z * x);
            }
        }
    }

    private int atmosphere(double x, double y, double z) {
        double length = Math.sqrt(x*x+y*y+z*z);
        double elevation = y/length;
        if (background.daylightDiscs && elevation > 0) {
            // The parent world's time-of-day Sun/Moon are local atmosphere features,
            // not the custom solar atlas. Use simple untextured angular discs.
            double alignment = (skySun.x*x+skySun.y*y+skySun.z*z)/length;
            if (alignment > .995) return 0xfff5d8;
            if (alignment < -.998) return 0xb6c0d4;
        }
        int from = background.horizon, to = elevation >= 0 ? background.zenith : background.nadir;
        double t = Math.min(1, Math.abs(elevation)*2);
        int color = 0;
        for (int shift=0;shift<=16;shift+=8) {
            int a=from>>shift&255, b=to>>shift&255;
            color |= Math.clamp((int)Math.round(a+(b-a)*t),0,255)<<shift;
        }
        return color;
    }

    private static int skyColor(double x, double y, double z) {
        double ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        int face;
        double u, v, size;
        if (az >= ax && az >= ay) {
            face = z > 0 ? 0 : 2;
            u = z > 0 ? x : -x;
            v = -y;
            size = az;
        } else if (ax >= ay) {
            face = x > 0 ? 1 : 3;
            u = x > 0 ? -z : z;
            v = -y;
            size = ax;
        } else {
            face = y > 0 ? 4 : 5;
            u = x;
            v = y > 0 ? z : -z;
            size = ay;
        }
        // On an exact cube edge choose the final texel of this face.
        double scale = 0.5 / size;
        return Atlas.SKY.sample(face, 0, Math.min(Math.nextDown(1.0), 0.5 + u * scale),
                Math.min(Math.nextDown(1.0), 0.5 + v * scale));
    }

    private void add(StripeFaces[] stripes, Cube cube) {
        if (cube.opacity == 0 || cube.faces == 0 || !cube.center.isFinite() || !cube.half.isFinite()
                || cube.half.x <= 0 || cube.half.y <= 0 || cube.half.z <= 0) return;
        var center = view.transform(cube.center.sub(eye, new Vector3d()));
        double radius = cube.half.length();
        // Reject distant off-screen belt objects before allocating corners and faces.
        if (center.z > radius || Math.abs(center.x) + center.z * slopeX > radius * planeX
                || Math.abs(center.y) + center.z * slopeY > radius * planeY) return;
        // A complete opaque box needs its back faces only from the inside.
        // Mesh surface carriers with explicit face masks do not describe a closed
        // volume themselves, so their surviving faces must also be double-sided.
        var localEye = cube.rotation.transformInverse(eye.sub(cube.center, new Vector3d()));
        boolean doubleSided = cube.opacity < 1 || cube.faces != ALL_FACES || Math.abs(localEye.x) <= cube.half.x
                && Math.abs(localEye.y) <= cube.half.y && Math.abs(localEye.z) <= cube.half.z;
        boolean transparent = cube.opacity < 1 && band != Band.DEPTH;

        Vector3d[] corners = new Vector3d[8];
        for (int i = 0; i < 8; i++) {
            var vertex = new Vector3d((i & 1) * 2 - 1, (i & 2) - 1, (i & 4) / 2 - 1).mul(cube.half);
            corners[i] = view.transform(cube.rotation.transform(vertex)).add(center);
        }
        for (int i = 0; i < CORNERS.length; i++) {
            if ((cube.faces & 1 << i) == 0) continue;
            Face face = new Face(cube, corners, i, doubleSided);
            if (face.left >= face.right || face.top >= face.bottom) continue;
            // A tiny face usually crosses one stripe. Never scan all scene faces
            // again for each output stripe of a high-resolution exposure.
            for (int stripe = face.top / STRIPE; stripe <= (face.bottom - 1) / STRIPE; stripe++) {
                var faces = stripes[stripe];
                (transparent ? faces.transparent : faces.opaque).add(face);
            }
        }
    }

    private final class Face {
        final Cube cube;
        final int index;
        final Vector3d u, v, normal;
        final double plane, du, dv, light;
        final int solidColour;
        int left = width, right, top = height, bottom;

        Face(Cube cube, Vector3d[] corners, int index, boolean doubleSided) {
            this.cube = cube;
            this.index = index;
            int[] order = CORNERS[index];
            var start = corners[order[0]];
            u = corners[order[1]].sub(start, new Vector3d());
            v = corners[order[3]].sub(start, new Vector3d());
            normal = v.cross(u, new Vector3d()).normalize();
            plane = normal.dot(start);
            u.div(u.lengthSquared());
            v.div(v.lengthSquared());
            du = -u.dot(start);
            dv = -v.dot(start);
            // Space stars are real nearby sources. In an ordinary dimension the
            // day/night light is directional, even for a distant loaded structure.
            var direction = background.space ? view.transform(sun.sub(cube.center, new Vector3d()))
                    : view.transform(skySun, new Vector3d());
            light = direction.lengthSquared() > 0 ? Math.max(0, normal.dot(direction.normalize())) : 0;
            solidColour = cube.row < 0 && band != Band.DEPTH
                    ? shade(cube.tint, light, cube.star, cube.thermal, 0, 0, 0) : 0;
            if (!doubleSided && plane >= 0) return;
            boolean behind = false, visible = false;
            for (int i : order) {
                var p = corners[i];
                if (p.z >= -0.001) {
                    behind = true;
                    continue;
                }
                visible = true;
                double x = width * 0.5 - focal * p.x / p.z;
                double y = height * 0.5 + focal * p.y / p.z;
                left = Math.min(left, (int) Math.floor(x));
                right = Math.max(right, (int) Math.ceil(x));
                top = Math.min(top, (int) Math.floor(y));
                bottom = Math.max(bottom, (int) Math.ceil(y));
            }
            if (visible && behind) {
                left = top = 0;
                right = width;
                bottom = height;
            }
            left = Math.max(0, left);
            top = Math.max(0, top);
            right = Math.min(width, right);
            bottom = Math.min(height, bottom);
        }

        boolean draw(int stripe, int minX, int minY, int maxX, int maxY,
                     int[] pixels, float[] depth, TransparentSamples samples, PixelRays rays) {
            int xStart = Math.max(left, minX), xEnd = Math.min(right, maxX);
            int yStart = Math.max(top, minY), yEnd = Math.min(bottom, maxY);
            if (xStart >= xEnd || yStart >= yEnd) return true;
            for (int y = yStart; y < yEnd; y++) {
                double dy = rays.y[y];
                for (int x = xStart; x < xEnd; x++) {
                    double dx = rays.x[x];
                    double t = plane / (normal.x * dx + normal.y * dy - normal.z);
                    int k = (y - stripe) * width + x;
                    if (!(t > 0.001 && t < depth[k])) continue;
                    double a = du + t * (u.x * dx + u.y * dy - u.z);
                    double b = dv + t * (v.x * dx + v.y * dy - v.z);
                    if (!(a >= 0 && a < 1 && b >= 0 && b < 1)) continue;
                    int colour;
                    if (cube.row < 0 && band != Band.DEPTH) {
                        colour = solidColour;
                    } else {
                        int rgb = cube.row < 0 ? cube.tint : Atlas.BODIES.sample(index, cube.row, a, b);
                        colour = shade(rgb, light, cube.star, cube.thermal, t, dx, dy);
                    }
                    if (samples != null) {
                        if (!samples.add(k, (float) t, colour, cube.opacity)) return false;
                    } else {
                        depth[k] = (float) t;
                        pixels[k] = colour;
                    }
                }
            }
            return true;
        }
    }

    private int shade(int rgb, double light, boolean star, float thermal, double t, double x, double y) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        double intensity = star ? 1 : background.ambient + background.diffuse * light;
        return switch (band) {
            case OPTICAL -> (int) (r * intensity) << 16 | (int) (g * intensity) << 8 | (int) (b * intensity);
            case INFRARED -> {
                // Pseudo-colour, not thermometry. Keep the original reflected-light/red
                // baseline in space, account for weather/daylight in ordinary dimensions,
                // then raise the independent emission signal towards hot white.
                if (thermal == 1) yield 0xffffff;
                double irradiance = background.space ? light : light * background.diffuse;
                double base = 0.15 + 0.52 * irradiance + 0.3 * r / 255;
                double heat = base + (1 - base) * thermal;
                int blue = (int) Math.min(255, 115 * (1 - heat) + 255 * (double) thermal);
                yield (int) Math.min(255, 480 * heat) << 16 | (int) (255 * heat * heat) << 8 | blue;
            }
            case ULTRAVIOLET -> {
                int flux = (int) ((star ? 255 : b * 0.75 + g * 0.25) * intensity);
                yield flux / 2 << 16 | flux / 4 << 8 | flux;
            }
            case DEPTH -> (int) Math.max(1, 255 - 23 * Math.log1p(t * Math.sqrt(1 + x * x + y * y))) * 0x010101;
        };
    }

    // Sample the original colours as each stripe is rendered, including for 6K exposures.
    private void samplePrint(int[] rgb, int stripe, byte[] print) {
        double scale = Math.min((double) PRINT_WIDTH / width, (double) PRINT_HEIGHT / height);
        int w = Math.max(1, (int) Math.round(width * scale));
        int h = Math.max(1, (int) Math.round(height * scale));
        for (int y = 0; y < h; y++) {
            int row = (2 * y + 1) * height / (2 * h) - stripe;
            if (row < 0 || row >= STRIPE) continue;
            int pixel = ((y + (PRINT_HEIGHT - h) / 2) * PRINT_WIDTH + (PRINT_WIDTH - w) / 2) * 3;
            for (int x = 0; x < w; x++) {
                int color = rgb[row * width + (2 * x + 1) * width / (2 * w)];
                print[pixel++] = (byte) (color >> 16);
                print[pixel++] = (byte) (color >> 8);
                print[pixel++] = (byte) color;
            }
        }
    }

    private void preview(int[] rgb, int stripe, List<String> rows) {
        int w = Math.min(width, 48), h = Math.clamp((int) Math.round(height * 0.67 * w / width), 1, 18);
        for (int y = rows.size(); y < h; y++) {
            int row = (2 * y + 1) * height / (2 * h) - stripe;
            if (row >= STRIPE) break;
            var line = new StringBuilder();
            for (int x = 0; x < w; x++) {
                int color = rgb[row * width + (2 * x + 1) * width / (2 * w)];
                int best = 0, distance = Integer.MAX_VALUE;
                for (int i = 0; i < 16; i++) {
                    int r = (color >> 16 & 255) - (PALETTE[i] >> 16);
                    int g = (color >> 8 & 255) - (PALETTE[i] >> 8 & 255);
                    int b = (color & 255) - (PALETTE[i] & 255);
                    int d = r * r + g * g + b * b;
                    if (d < distance) { distance = d; best = i; }
                }
                line.append(Character.forDigit(best, 16));
            }
            rows.add(line.toString());
        }
    }
}
