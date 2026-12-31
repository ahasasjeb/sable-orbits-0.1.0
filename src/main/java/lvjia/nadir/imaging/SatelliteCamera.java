package lvjia.nadir.imaging;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.satellite.Satellite;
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
        return expose(container.getLevel(), OrbitalSpace.active(body) ? solar : null, container, eye(body, pose),
                new Quaterniond(pose.orientation()), band, w, h, fov, centerTarget);
    }
}
