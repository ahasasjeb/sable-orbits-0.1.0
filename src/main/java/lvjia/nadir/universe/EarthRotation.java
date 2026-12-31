package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Lock Earth's solar day to the Overworld clock while retaining its physical orbit. */
public final class EarthRotation {
    private EarthRotation() {}

    public static void sync(ServerLevel level, ServerSubLevelContainer container, SolarSystem system) {
        var earth = system.find(container, Celestial.EARTH);
        var sun = system.sun(container);
        if (earth == null || sun == null || earth.getMassTracker().isInvalid() || sun.getMassTracker().isInvalid()) return;
        var world = level.getServer().overworld();
        var pose = earth.logicalPose();
        var pipeline = container.physicsSystem().getPipeline();
        var light = Celestial.center(sun, sun.logicalPose()).sub(Celestial.center(earth, pose));
        long now = world.getDayTime();
        // The plot's +Y plain is on the equator so vanilla crops, fluids
        // and village templates share a normal day/night cycle.
        Quaterniond target = orientation(light, solarPhase(now)).rotateZ(-Math.PI / 2);
        // Snap clock jumps (sleep, commands, load) and correct accumulated drift.
        // Only angular motion is controlled. Linear impulses remain in the physics pipeline.
        if (Math.abs(target.dot(pose.orientation())) < (1 - 1e-10) * Math.sqrt(pose.orientation().lengthSquared())) {
            pipeline.teleport(earth, pose.position(), target);
            earth.updateBoundingBox();
            earth.forceUpdateGlobalBounds();
        }
        if (!level.tickRateManager().runsNormally()) return;

        long next = now;
        if (world.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
            float rate = world.getDayTimePerTick();
            next += rate < 0 ? 1 : (long) (world.getDayTimeFraction() + rate);
        }
        light.fma(0.05, OrbitalSpace.velocity(sun, pipeline, new Vector3d()));
        light.fma(-0.05, OrbitalSpace.velocity(earth, pipeline, new Vector3d()));
        Quaterniond future = orientation(light, solarPhase(next)).rotateZ(-Math.PI / 2);
        Vector3d delta = spin(target, future).sub(pipeline.getAngularVelocity(earth, new Vector3d()));
        pipeline.addLinearAndAngularVelocity(earth, new Vector3d(), delta);
    }

    static double solarPhase(long tick) {
        return Math.floorMod(tick, 24_000) / 24_000.0 - 0.25;
    }

    static Quaterniond orientation(Vector3d light, double dayFraction) {
        // Keep the pole fixed in inertial space. Noon aligns +X with the Sun's
        // equatorial projection, leaving its seasonal declination intact.
        var equator = new Quaterniond().rotateX(OrbitMath.OBLIQUITY);
        var local = equator.transformInverse(light, new Vector3d());
        double longitude = Math.atan2(local.z, local.x);
        return equator.rotateY(-longitude - Math.TAU * dayFraction);
    }

    static Vector3d spin(Quaterniond current, Quaterniond next) {
        Quaterniond change = new Quaterniond(next).mul(new Quaterniond(current).conjugate());
        // q and -q describe the same rotation. Use the short arc across the noon wrap.
        if (change.w < 0) change.mul(-1);
        Vector3d axis = new Vector3d(change.x, change.y, change.z);
        double length = axis.length();
        if (length == 0) return axis;
        return axis.mul(40 * Math.atan2(length, change.w) / length);
    }
}
