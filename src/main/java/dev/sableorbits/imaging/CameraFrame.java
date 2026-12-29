package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/** Software camera, independent of client render distance, the GPU and live level state. */
public final class CameraFrame {
    public enum Band { OPTICAL, INFRARED, ULTRAVIOLET, DEPTH }
    record Cube(Vector3d center, Quaterniond rotation, Vector3d half, int row, int tint, boolean star) {}
    record Photo(byte[] png, List<String> preview, byte[] print) {}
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
    private final Vector3d eye, sun;
    private final Quaterniond view;
    volatile int progress;

    CameraFrame(Band band, int width, int height, double fov, Vector3d eye, Quaterniond orientation, Vector3d sun) {
        if (width < 1 || height < 1 || width > 6144 || height > 3456 || !(fov >= 1 && fov <= 150))
            throw new IllegalArgumentException("Expected 1..6144 x 1..3456 and horizontal FOV 1..150 degrees");
        this.band = band;
        this.width = width;
        this.height = height;
        this.fov = fov;
        this.eye = new Vector3d(eye);
        this.sun = new Vector3d(sun);
        view = new Quaterniond(orientation).normalize().conjugate();
        focal = width * 0.5 / Math.tan(Math.toRadians(fov / 2));
        slopeX = width * 0.5 / focal;
        slopeY = height * 0.5 / focal;
        planeX = Math.hypot(1, slopeX);
        planeY = Math.hypot(1, slopeY);
    }

    Photo render(List<Cube> scene) throws IOException {
        var faces = new ArrayList<Face>();
        for (var cube : scene) add(faces, cube);
        int[] rgb = new int[width * STRIPE];
        float[] depth = new float[width * STRIPE];
        var preview = new ArrayList<String>();
        byte[] print = new byte[PRINT_BYTES];
        try (var output = new PngWriter(width, height)) {
            for (int y = 0; y < height; y += STRIPE) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Camera stopped");
                int size = width * Math.min(STRIPE, height - y);
                if (band != Band.OPTICAL) Arrays.fill(rgb, 0, size, 0);
                Arrays.fill(depth, 0, size, Float.POSITIVE_INFINITY);
                for (var face : faces) if (face.top < y + STRIPE && face.bottom > y) face.draw(y, rgb, depth);
                if (band == Band.OPTICAL) sky(y, rgb, depth);
                for (int row = 0; row < STRIPE && y + row < height; row++) output.writeRow(rgb, row * width);
                preview(rgb, y, preview);
                samplePrint(rgb, y, print);
                progress = Math.min(99, (y + STRIPE) * 100 / height);
            }
            return new Photo(output.finish(), List.copyOf(preview), print);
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
                    pixels[k] = skyColor(ray.x + right.x * x, ray.y + right.y * x, ray.z + right.z * x);
            }
        }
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

    private void add(List<Face> faces, Cube cube) {
        var center = view.transform(cube.center.sub(eye, new Vector3d()));
        double radius = cube.half.length();
        // Reject distant off-screen belt objects before allocating corners and faces.
        if (center.z > radius || Math.abs(center.x) + center.z * slopeX > radius * planeX
                || Math.abs(center.y) + center.z * slopeY > radius * planeY) return;
        Vector3d[] corners = new Vector3d[8];
        for (int i = 0; i < 8; i++) {
            var vertex = new Vector3d((i & 1) * 2 - 1, (i & 2) - 1, (i & 4) / 2 - 1).mul(cube.half);
            corners[i] = view.transform(cube.rotation.transform(vertex)).add(center);
        }
        for (int i = 0; i < CORNERS.length; i++) {
            Face face = new Face(cube, corners, i);
            if (face.left < face.right && face.top < face.bottom) faces.add(face);
        }
    }

    private final class Face {
        final Cube cube;
        final int index;
        final Vector3d u, v, normal;
        final double plane, du, dv, light;
        int left = width, right, top = height, bottom;

        Face(Cube cube, Vector3d[] corners, int index) {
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
            light = cube.star ? 1 : Math.max(0, normal.dot(view.transform(sun.sub(cube.center, new Vector3d())).normalize()));
            if (plane >= 0) return;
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

        void draw(int stripe, int[] pixels, float[] depth) {
            for (int y = Math.max(top, stripe); y < Math.min(bottom, stripe + STRIPE); y++) {
                double dy = (height * 0.5 - y - 0.5) / focal;
                for (int x = left; x < right; x++) {
                    double dx = (x + 0.5 - width * 0.5) / focal;
                    double t = plane / (normal.x * dx + normal.y * dy - normal.z);
                    int k = (y - stripe) * width + x;
                    if (!(t > 0.001 && t < depth[k])) continue;
                    double a = du + t * (u.x * dx + u.y * dy - u.z);
                    double b = dv + t * (v.x * dx + v.y * dy - v.z);
                    if (!(a >= 0 && a < 1 && b >= 0 && b < 1)) continue;
                    depth[k] = (float) t;
                    int color = cube.row < 0 ? cube.tint : Atlas.BODIES.sample(index, cube.row, a, b);
                    pixels[k] = shade(color, light, cube.star, t, dx, dy);
                }
            }
        }
    }

    private int shade(int rgb, double light, boolean star, double t, double x, double y) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        double intensity = 0.25 + 0.75 * light;
        return switch (band) {
            case OPTICAL -> (int) (r * intensity) << 16 | (int) (g * intensity) << 8 | (int) (b * intensity);
            case INFRARED -> {
                double heat = star ? 1 : (0.15 + 0.52 * light + 0.3 * r / 255);
                yield (int) Math.min(255, 480 * heat) << 16 | (int) (255 * heat * heat) << 8
                        | (int) (star ? 255 : 115 * (1 - heat));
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
