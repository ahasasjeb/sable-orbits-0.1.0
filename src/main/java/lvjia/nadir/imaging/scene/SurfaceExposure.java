package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.CloudLayer;
import lvjia.nadir.world.EarthTerrain;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetDaylight;
import lvjia.nadir.world.weather.CloudFlash;
import lvjia.nadir.world.weather.PlanetWeather;
import lvjia.nadir.world.weather.PrecipitationField;
import net.minecraft.server.level.ServerLevel;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;

/** Convert the local climate to optical primitives on the server thread. Nothing
 * placed in an exposure retains this atlas, its level, or its moving plot. */
record SurfaceExposure(PlanetAtlas atlas, SceneView.Pose pose, Vector3d center) {
    static SurfaceExposure nearer(ServerLevel level, SurfaceExposure current, ServerSubLevel body,
                                  Celestial type, SceneView.Pose pose, Vector3d center, Vector3d eye) {
        if (type != Celestial.EARTH && type != Celestial.TITAN && type != Celestial.VENUS && !Atmosphere.giant(type))
            return current;
        // Compare in orbital coordinates, not Minecraft's repeating vertical charts.
        double range = type == Celestial.EARTH ? EarthTerrain.RELIEF + 4 : 5;
        double half = type.width() * .5;
        double limit = (half + range) * pose.largestScale;
        if (eye.distanceSquared(center) > 3 * limit * limit) return current;
        var local = pose.rotation.transformInverse(eye.sub(center, new Vector3d())).div(pose.scale);
        double altitude = Math.abs(local.get(local.maxComponent())) - half;
        if (altitude > range || current != null && current.atlas.altitude() <= altitude) return current;
        for (var entry : GravityFields.planets(level)) if (entry.id().equals(body.getUniqueId())) {
            return new SurfaceExposure(new PlanetAtlas(body, entry, local, altitude), pose, center);
        }
        return current;
    }

    SceneLighting capture(ServerLevel level, SceneView view, Vector3d eye, SceneLighting lighting,
                          List<CameraFrame.Cube> out, SceneCapture.Budget budget) {
        var type = atlas.planet().type();
        double direct = CloudLayer.directSky(type, true, atlas.altitude());
        if (direct == 1 && level.getRainLevel(1) == 0) return lighting;
        var local = atlas.local();
        var column = PlanetWeather.column(level, atlas, local, 1);
        var weather = column.weather();
        double radius = Math.abs(local.get(local.maxComponent()));
        var toSun = lighting.light().sub(eye, new Vector3d());
        double solarDistance2 = toSun.lengthSquared();
        double daylight = solarDistance2 == 0 ? 1 : Math.clamp(.5 + 2 * atlas.worldUp().dot(toSun) / Math.sqrt(solarDistance2), 0, 1);
        double exposure = PlanetDaylight.exposure(solarDistance2);
        long tick = level.getGameTime();
        var air = type == Celestial.EARTH ? Atmosphere.atAltitude(type, atlas.altitude() * 55) : Atmosphere.terrain(type, atlas.altitude());
        double wet = weather.intensity() * air.opacity();
        int alpha = (int) Math.round(255 * (1 - direct * (1 - wet)));
        if (alpha > 0) {
            // A scattering boundary beyond the local drops, hulls and cloud meshes.
            // It masks the real catalog, Sun, moons and corona by depth, not with a
            // replacement skybox or a full-frame tint that would also hide the cabin.
            int sky = SceneLighting.blend(air.skyColor(), 0x6f7e91, type == Celestial.EARTH ? wet * .76 : wet * .25);
            // Giants have transient local flashes, not a globally darker sky every
            // time someone requests thunder on Earth.
            double darken = type == Celestial.EARTH ? 1 - .4 * weather.thunder() : 1;
            int color = SceneLighting.brightness(sky, (.04 + .96 * daylight) * exposure * darken);
            float flash = CloudFlash.local(type, column.up(), tick, local, column.atRadius(radius).thunder());
            if (flash > 0) color = SceneLighting.blend(color, 0xdce7ff, .4 * flash);
            double ceiling = Math.max(radius, column.ceilingRadius()) + 1.0 / 64;
            budget.add(384);
            out.add(new CameraFrame.Cube(center, pose.rotation, pose.half(ceiling, ceiling, ceiling),
                    CameraFrame.ALL_FACES, new CameraFrame.FlatOverlay(alpha << 24 | color)));
        }
        double brightness = .38 + .62 * daylight * exposure;
        var field = PrecipitationField.capture(level, atlas, local, 1);
        field.visit(local, tick, (kind, x, y, z, up, w, h, alphaDrop) -> {
            var p = pose.rotation.transform(new Vector3d(x, y, z).mul(pose.scale)).add(center);
            if (!view.visible(p, Math.hypot(w, h) * pose.largestScale)) return;
            var vertical = new Vector3d(up.getStepX(), up.getStepY(), up.getStepZ());
            var side = vertical.cross(new Vector3d(x,y,z).sub(local), new Vector3d());
            if (side.lengthSquared() < 1e-9) side.set(vertical.y == 0 ? 0 : 1, vertical.y == 0 ? 1 : 0, 0);
            pose.rotation.transform(side.normalize().mul(pose.scale));
            pose.rotation.transform(vertical.mul(pose.scale));
            var half = new Vector3d(w * side.length(), h * vertical.length(), .001);
            side.normalize();
            vertical.normalize();
            var normal = side.cross(vertical, new Vector3d()).normalize();
            var rotation = new Quaterniond().setFromNormalized(new Matrix3d(side, vertical, normal));
            int color = SceneLighting.brightness(PrecipitationField.rgb(kind), brightness);
            // CameraFrame face +Z coincides with the same zero-thickness quad the display draws.
            budget.add(384);
            out.add(new CameraFrame.Cube(p.fma(-half.z, normal), rotation, half, 1,
                    new CameraFrame.FlatOverlay(Math.round(255 * alphaDrop) << 24 | color)));
        });
        if (alpha == 0) return lighting;
        // Direct sunlight becomes diffuse, rather than leaving hard noon lighting
        // on nearby hulls under a locked Venus deck. Emissive materials keep their own light.
        double cover = alpha / 255d;
        var bg = lighting.background();
        double ambient = bg.ambient() * (1 - cover) + (.08 + .44 * daylight * exposure) * cover;
        return new SceneLighting(new CameraFrame.Background(bg.space(), bg.zenith(), bg.horizon(), bg.nadir(),
                ambient, bg.diffuse() * (1 - cover), bg.daylightDiscs()), lighting.light());
    }
}
