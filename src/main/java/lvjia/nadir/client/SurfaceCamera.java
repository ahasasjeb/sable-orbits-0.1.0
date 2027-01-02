package lvjia.nadir.client;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** A single render-time origin and local vertical for the eye, horizon and detached camera boom. */
public record SurfaceCamera(Vec3 footCenter, Vec3 up) {
    public interface Source {
        SurfaceCamera nadir$cameraFrame();
    }

    public static SurfaceCamera sample(Player player, float partial) {
        var surface = SurfaceWalker.surface(player);
        if (surface == null || !(surface.body() instanceof ClientSubLevel body)) return null;
        var core = body.getPlot().getCenterBlock();
        double cx = core.getX() + .5, cy = core.getY() + .5, cz = core.getZ() + .5;
        // Interpolate on the moving body, not along a world-space chord or in last tick's axes.
        var local = new Vector3d(surface.local());
        if (partial < 1) {
            var old = body.lastPose().transformPositionInverse(
                    new Vector3d(player.xo, player.yo + SurfaceWalker.RADIUS, player.zo)).sub(cx, cy, cz);
            if (old.distanceSquared(local) <= 4) local.lerp(old, 1.0 - partial); // don't smear a teleport
        }
        var render = body.renderPose(partial);
        var up = render.orientation().transform(PlanetAtlas.up(local));
        var foot = render.transformPosition(local.add(cx, cy, cz));
        return new SurfaceCamera(new Vec3(foot.x, foot.y, foot.z), new Vec3(up.x, up.y, up.z));
    }

    public Vec3 eye(double height) {
        return footCenter.add(up.scale(height - SurfaceWalker.RADIUS));
    }

    public float roll(float yaw, float pitch) {
        return roll(up,yaw,pitch);
    }

    public static float roll(Vec3 up,float yaw,float pitch) {
        var view = new Quaternionf().rotationYXZ((float) Math.toRadians(180 - yaw), (float) Math.toRadians(-pitch), 0);
        var local = view.transformInverse(new Vector3f((float) up.x, (float) up.y, (float) up.z));
        return (float) Math.toDegrees(Math.atan2(local.x, local.y));
    }
}
