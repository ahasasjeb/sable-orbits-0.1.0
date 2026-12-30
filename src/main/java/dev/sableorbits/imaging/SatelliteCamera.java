package dev.sableorbits.imaging;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.satellite.Satellite;
import dev.sableorbits.satellite.UserSatellites;
import dev.sableorbits.universe.Celestial;
import dev.sableorbits.universe.SolarSystem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** The satellite lens and existing flight-controller shutter on the shared camera service. */
@EventBusSubscriber(modid = SableOrbits.ID)
public final class SatelliteCamera extends Camera {
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        if (!hasQueue(event.getServer())) return;
        // Camera.Lifecycle has already closed admission and cancelled incomplete exposures.
        // Preserve the last completed print before the final world save.
        var space = event.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, SableOrbits.SPACE));
        if (space == null) return;
        Satellite.get(space).flushCameraPrint();
        for (var craft : UserSatellites.get(space).craft.values()) craft.flushCameraPrint();
    }

    public static Vector3d eye(ServerSubLevel body) {
        return eye(body, body.logicalPose());
    }

    private static Vector3d eye(ServerSubLevel body, Pose3dc pose) {
        return Celestial.center(body, pose, 1)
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
        return expose(container.getLevel(), solar, container, eye(body, pose),
                new Quaterniond(pose.orientation()), band, w, h, fov, centerTarget);
    }
}
