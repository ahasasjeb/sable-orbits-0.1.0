package lvjia.nadir.imaging;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.satellite.Satellite;
import lvjia.nadir.satellite.SolarTracking;
import lvjia.nadir.satellite.UserSatellites;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.PlanetaryWorld;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Map;

/** The satellite lens and existing flight-controller shutter on the shared camera service. */
@EventBusSubscriber(modid = Nadir.ID)
public final class SatelliteCamera extends Camera {
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        if (!hasQueue(event.getServer())) return;
        // Camera.Lifecycle has already closed admission and cancelled incomplete exposures.
        // Preserve the last completed print before the final world save.
        var space = PlanetaryWorld.orbit(event.getServer());
        if (space == null) return;
        Satellite.get(space).flushCameraPrint();
        for (var craft : UserSatellites.get(space).craft.values()) craft.flushCameraPrint();
    }

    public static Vector3d eye(ServerSubLevel body) {
        return eye(body, body.logicalPose());
    }

    private static Vector3d eye(ServerSubLevel body, Pose3dc pose) {
        return Celestial.center(body, pose)
                .add(pose.orientation().transform(new Vector3d(-3.5, 3.5, -7).div(16)));
    }

    public int capture(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel body,
                       CameraFrame.Band band, int w, int h, double fov) {
        return capture(solar, container, body, band, w, h, fov, null);
    }

    public int capture(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel body,
                       CameraFrame.Band band, int w, int h, double fov, Vector3d centerTarget) {
        if (body.isRemoved()) throw new IllegalArgumentException("Camera no longer exists");
        var pose = body.logicalPose();
        if (!OrbitalSpace.active(body)) solar = null;
        var orientation = new Quaterniond(pose.orientation()).normalize();
        Map<String, Object> sensor = Map.of();
        if (solar != null && band == CameraFrame.Band.OPTICAL) {
            var sun = solar.sun(container);
            if (sun != null && !sun.getMassTracker().isInvalid()) {
                var observer = Nadir.center(body);
                var center = Celestial.center(sun, sun.logicalPose());
                solar.sight.sample(solar, container);
                sensor = sunlight(observer, orientation, center, solar.sight.clear(observer, center, sun.getUniqueId()));
            }
        }
        return expose(container.getLevel(), solar, container, eye(body, pose),
                orientation, band, w, h, fov, centerTarget, sensor, null);
    }

    public int telescope(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel body,
                         Celestial type, int size) {
        var target = solar.find(container, type);
        if (target == null || target.isRemoved() || type.side <= 0)
            throw new IllegalArgumentException("Expected a named planet, moon or sun");
        var pose = body.logicalPose();
        var eye = eye(body, pose);
        boolean terrain = PlanetaryWorld.isSurface(container.getLevel());
        var center = type.namedAsteroid() && !terrain ? Nadir.center(target) : Celestial.center(target, target.logicalPose());
        double side = type.opticalWidth(terrain ? type.width() : type.side, eye.distance(center));
        var scope = Telescope.aim(type.id(), eye, new Quaterniond(pose.orientation()).normalize(), center, side);
        solar.sight.sample(solar, container);
        if (!solar.sight.clear(eye, center, target.getUniqueId()))
            throw new IllegalArgumentException("Telescope target occulted");
        return expose(container.getLevel(), solar, container, eye, scope.orientation(), CameraFrame.Band.OPTICAL,
                size, size, scope.fov(), center, Map.of(), scope);
    }

    // An ideal omnidirectional sun sensor at the spacecraft mass centre. The
    // ephemeris origin is the Sun itself, which moves around the barycentre.
    static Map<String, Object> sunlight(Vector3d observer, Quaterniond orientation, Vector3d center, boolean visible) {
        if (!visible || center.distanceSquared(observer) < 1) return Map.of("flux", 0.0);
        var ray = center.sub(observer, new Vector3d());
        double flux = SolarTracking.irradiance(ray.lengthSquared());
        orientation.transformInverse(ray.normalize());
        return Map.of("flux", flux, "ray", CameraFrame.xyz(ray), "origin", CameraFrame.xyz(center));
    }
}
