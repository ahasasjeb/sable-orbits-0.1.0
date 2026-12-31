package lvjia.nadir.universe;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static lvjia.nadir.Nadir.center;

public final class OrbitDemo {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Vector3dc ZERO = new Vector3d();
    private final UUID heavy, light;
    private boolean started, lost;
    private int reported;
    private double elapsed, phase, prevAngle, radius, minR, maxR, mA, mB, maxBarycenterDrift, lastA, lastB;
    private Vector3d initialBarycenter;

    public OrbitDemo(UUID a, UUID b) { heavy = a; light = b; }

    private static ServerSubLevel loaded(ServerSubLevelContainer c, UUID uuid) {
        if (!(c.getSubLevel(uuid) instanceof ServerSubLevel b) || b.isRemoved() || b.getMassTracker().isInvalid()) return null;
        return b;
    }

    public void beforeStep(ServerSubLevelContainer c, SubLevelPhysicsSystem system, double dt, boolean solar) {
        if (!started) start(c, system);
        if (!solar || !started || lost) return;
        var a = loaded(c, heavy);
        var b = loaded(c, light);
        if (a != null && b != null) {
            new Gravity(dt, OrbitMath.G - OrbitMath.SOLAR_G).step(List.of(a, b), system.getPipeline(), null);
        }
    }

    private void start(ServerSubLevelContainer c, SubLevelPhysicsSystem system) {
        ServerSubLevel a = loaded(c, heavy), b = loaded(c, light);
        if (a == null || b == null) return;
        mA = a.getMassTracker().getMass();
        mB = b.getMassTracker().getMass();
        Vector3d pa = center(a), pb = center(b);
        Vector3d relative = pb.sub(pa, new Vector3d());
        radius = minR = maxR = relative.length();
        prevAngle = Math.atan2(relative.z, relative.x);
        initialBarycenter = pa.mul(mA, new Vector3d()).fma(mB,pb).div(mA+mB);
        double eccentricity = .015;
        double pericenterSpeed = Math.sqrt(OrbitMath.G * (mA + mB) * (1 + eccentricity) / radius);
        Vector3d tangent = relative.cross(new Vector3d(0, 1, 0), new Vector3d()).normalize(pericenterSpeed);
        setVelocity(system.getPhysicsHandle(a), tangent.mul(-mB/(mA+mB),new Vector3d()));
        setVelocity(system.getPhysicsHandle(b), tangent.mul( mA/(mA+mB),new Vector3d()));
        started = true;
        LOG.info("[sable_orbits] DEMO_START {}", summary());
    }

    public void sample(ServerSubLevelContainer c, double dt) {
        if (!started || lost) return;
        ServerSubLevel a = loaded(c,heavy), b = loaded(c,light);
        if (a == null || b == null) { lost = true; LOG.warn("[sable_orbits] DEMO_LOST_BODY"); return; }
        Vector3d pa = center(a), pb = center(b);
        Vector3d r = pb.sub(pa,new Vector3d());
        double distance = r.length(), angle = Math.atan2(r.z,r.x);
        elapsed += dt;
        phase += Math.IEEEremainder(angle-prevAngle,2*Math.PI);
        prevAngle = angle;
        minR = Math.min(minR,distance); maxR = Math.max(maxR,distance);
        Vector3d center = pa.mul(mA,new Vector3d()).fma(mB,pb).div(mA+mB);
        maxBarycenterDrift = Math.max(maxBarycenterDrift, center.distance(initialBarycenter));
        lastA = pa.distance(center); lastB = pb.distance(center);
        int turns = (int)(Math.abs(phase)/(2*Math.PI));
        if (turns > reported && turns <= 10) {
            reported = turns;
            LOG.info("[sable_orbits] DEMO_ORBIT_COMPLETE {}",summary());
        }
    }

    public static void setVelocity(RigidBodyHandle handle, Vector3d target) {
        Vector3d current = handle.getLinearVelocity(new Vector3d());
        handle.addLinearAndAngularVelocity(target.sub(current), ZERO);
    }

    public String summary() {
        if (!started) return "Demo is waiting for its first physics step.";
        return String.format(Locale.ROOT,
                "masses %.2f:%.2f | t=%.2fs | turns=%.3f | separation %.3f..%.3f (start %.3f) | radii %.3f / %.3f | max COM drift %.5f%s",
                mA,mB,elapsed,Math.abs(phase)/(2*Math.PI),minR,maxR,radius,lastA,lastB,maxBarycenterDrift,
                lost ? " | body unloaded or removed" : "");
    }
}
