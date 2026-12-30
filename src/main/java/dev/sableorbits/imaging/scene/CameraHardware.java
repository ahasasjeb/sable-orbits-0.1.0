package dev.sableorbits.imaging.scene;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.sableorbits.imaging.CameraFrame;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Use our actual bundled kit meshes. In particular the lens is not a solid 1x1x1 camera core. */
final class CameraHardware {
    static final List<Part> CORE = read("satellite"), MOUNT = read("solar_mount"), WING = read("solar_panel");
    record Part(Vector3d center, Vector3d half, int rgb, int faces) {}
    private static List<Part> read(String name) {
        try (var reader = new InputStreamReader(Objects.requireNonNull(CameraHardware.class.getResourceAsStream(
                "/assets/sable_orbits/models/block/" + name + ".json")), StandardCharsets.UTF_8)) {
            var obj = JsonParser.parseReader(reader).getAsJsonObject();
            var textures = obj.getAsJsonObject("textures");
            List<Part> result = new ArrayList<>();
            for (var elem : obj.getAsJsonArray("elements")) {
                var e = elem.getAsJsonObject();
                var low = vec(e, "from").div(16);
                var high = vec(e, "to").div(16);
                var center = high.add(low, new Vector3d()).mul(0.5);
                var half = high.sub(low, new Vector3d()).mul(0.5);
                var groups = new java.util.LinkedHashMap<Integer, Integer>();
                var faces = e.getAsJsonObject("faces");
                String[] directions = {"south", "east", "north", "west", "up", "down"};
                for (int i = 0; i < directions.length; i++) {
                    if (!faces.has(directions[i])) continue;
                    var key = faces.getAsJsonObject(directions[i]).get("texture").getAsString();
                    int rgb = color(textures.get(key.substring(1)).getAsString());
                    groups.merge(rgb, 1 << i, (a, b) -> a | b);
                }
                groups.forEach((rgb, mask) -> result.add(new Part(center, half, rgb, mask)));
            }
            return List.copyOf(result);
        } catch (Exception e) { throw new IllegalStateException("Invalid bundled camera hardware: " + name, e); }
    }
    private static Vector3d vec(JsonObject obj, String name) {
        var a = obj.getAsJsonArray(name);
        return new Vector3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }
    private static int color(String texture) {
        return switch (texture.substring(texture.lastIndexOf('/') + 1)) {
            case "light_blue_stained_glass" -> 0x73bde8;
            case "iron_block" -> 0xd5d7d8;
            case "gold_block" -> 0xe9be3f;
            case "black_concrete" -> 0x262729;
            case "netherite_block" -> 0x454047;
            case "sea_lantern" -> 0xabcfc4;
            case "blue_concrete" -> 0x34468b;
            case "light_blue_concrete" -> 0x398db4;
            default -> 0xa0a0a0;
        };
    }
    static void emit(List<Part> model, SceneView.Pose pose, Vector3d origin, Quaterniond hinge,
                     Vector3d pivot, List<CameraFrame.Cube> result) {
        emit(model, pose, origin, hinge, pivot, result, 0);
    }

    static void emit(List<Part> model, SceneView.Pose pose, Vector3d origin, Quaterniond hinge,
                     Vector3d pivot, List<CameraFrame.Cube> result, float thermal) {
        for (Part p : model) {
            var c = hinge.transform(new Vector3d(p.center).sub(pivot)).add(pivot).add(origin);
            result.add(new CameraFrame.Cube(pose.world(c.x, c.y, c.z), new Quaterniond(pose.rotation).mul(hinge),
                    pose.half(p.half.x, p.half.y, p.half.z), -1, p.rgb, false, 1, p.faces, thermal));
        }
    }
    private CameraHardware() {}
}
