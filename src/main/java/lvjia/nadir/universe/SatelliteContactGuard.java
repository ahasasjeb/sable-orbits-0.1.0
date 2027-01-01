package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;

import java.util.ArrayList;

/** Last-substep contact guard for fast satellites. Away from a swept collider there is no
 * impulse, even in freefall. It never buys engine thrust, changes position or changes dt. */
final class SatelliteContactGuard {
    private static final Vector3d ZERO = new Vector3d();
    private static final int MANIFOLD_PASSES = 8;
    private static final double SPEED = 48;
    private final ArrayList<Motion> frame = new ArrayList<>();
    private final Vector3d relative = new Vector3d(), delta = new Vector3d(), normal = new Vector3d(),
            bestNormal = new Vector3d(), bestRelative = new Vector3d(), reaction = new Vector3d(), local = new Vector3d();
    private final ArrayList<Impact> impacts = new ArrayList<>();
    private record Impact(Motion craft, Motion obstacle, Vector3d normal, boolean sticking) {}
    private int count;
    private double maxSpeed;
    private boolean enabled;

    private static final class Motion {
        ServerSubLevel body;
        final Vector3d velocity = new Vector3d(), origin = new Vector3d();
        double mass, radius;
        boolean satellite;
    }

    void begin(boolean satellites) {
        for (int i = 0; i < count; i++) frame.get(i).body = null; // never retain removed plots
        impacts.clear();
        count = 0;
        maxSpeed = 0;
        enabled = satellites;
    }

    void record(ServerSubLevel body, Vector3d pendingImpulse, double mass, PhysicsPipeline pipeline, boolean satellite) {
        if (!enabled) return;
        // All bodies, once per native substep (NOT once per satellite). A four-tick velocity
        // snapshot misses targets that have just received a large external or collision impulse.
        if (count == frame.size()) frame.add(new Motion());
        var m = frame.get(count++);
        m.body = body;
        m.mass = mass;
        m.satellite = satellite;
        pipeline.getLinearVelocity(body, m.velocity).fma(1 / mass, pendingImpulse);
        maxSpeed = Math.max(maxSpeed, m.velocity.length());
    }

    void finish(PhysicsPipeline pipeline, double dt) {
        if (!(dt > 0) || !enabled || 2 * maxSpeed <= SPEED) return;
        for (int i = 0; i < count; i++) {
            var m = frame.get(i);
            OrbitalSpace.global(m.body, m.origin.set(m.body.logicalPose().position()));
            m.radius = radius(m.body);
        }
        for (int i = 0; i < count; i++) {
            var craft = frame.get(i);
            if (!craft.satellite || craft.velocity.length() + maxSpeed <= SPEED) continue;
            // A glancing hit can leave enough tangent travel to cross a second wall inside
            // the same substep. Re-sweep the projected path, including the SAME plot.
            for (int j = 0; j <= MANIFOLD_PASSES; j++)
                if (!contact(craft, pipeline, dt, j == 0, j == MANIFOLD_PASSES)) break;
        }
    }

    private boolean contact(Motion craft, PhysicsPipeline pipeline, double dt, boolean initial, boolean atLimit) {
        double earliest = 1 - 1e-8;
        Motion hit = null;
        for (int i = 0; i < count; i++) {
            var other = frame.get(i);
            if (craft == other) continue;
            craft.velocity.sub(other.velocity, delta);
            if ((initial && delta.lengthSquared() <= SPEED * SPEED) || delta.lengthSquared() * dt * dt < .25 * .25)
                continue;
            craft.origin.sub(other.origin, relative);
            if (!mayHit(relative, delta, dt, craft.radius + other.radius + 2)) continue;
            var sweep = new PlotSweep(craft.body, other.body, relative, delta, pipeline, dt);
            double fraction = sweep.first(normal);
            if (fraction < earliest && normal.dot(delta) < 0) {
                hit = other;
                earliest = fraction;
                bestNormal.set(normal);
                bestRelative.set(delta);
            }
        }
        if (hit == null) return false;
        // Advance up to impact; both bodies share the remaining normal travel (zero restitution).
        // This is the AVERAGE normal velocity for drift, not the separating velocity after impact.
        // Finish the physical impulse after the native substep, without changing that drift.
        // In a pathological acute wedge, normal-only iterations need not converge before
        // our work limit. Only if a fresh, ninth solid hit remains, dissipate the residual
        // tangential travel at that contact too. Never use a broad-phase bound as a wall.
        impacts.add(new Impact(craft, hit, new Vector3d(bestNormal), atLimit));
        if (atLimit) stick(bestRelative, earliest, craft.mass, hit.mass, reaction);
        else project(bestNormal, bestRelative, earliest, craft.mass, hit.mass, reaction);
        impulse(craft, reaction, pipeline);
        impulse(hit, reaction.negate(), pipeline);
        return true;
    }

    private void impulse(Motion m, Vector3d push, PhysicsPipeline pipeline) {
        // Subsequent checks observe the new velocity even when the native backend defers kicks.
        m.velocity.fma(1 / m.mass, push);
        maxSpeed = Math.max(maxSpeed, m.velocity.length());
        m.body.logicalPose().transformNormalInverse(local.set(push));
        pipeline.applyLinearAndAngularImpulse(m.body, local, ZERO, true);
    }

    /** Runs after Rapier position integration and residual-drift bookkeeping. In particular
     * a small oblique solid can already be behind the tangent: a next-step overlap test
     * alone cannot remove that past contact's incoming velocity. Never repeat a native
     * restitution impulse if Rapier has already made the contact separate. */
    void afterStep(PhysicsPipeline pipeline) {
        if (impacts.isEmpty()) return;
        for (var hit : impacts) {
            var a = hit.craft;
            var b = hit.obstacle;
            if (a.body.isRemoved() || b.body.isRemoved() || a.body.getMassTracker().isInvalid()
                    || b.body.getMassTracker().isInvalid()) continue;
            pipeline.getLinearVelocity(a.body, relative);
            relative.sub(pipeline.getLinearVelocity(b.body, delta));
            if (!complete(hit.normal, relative, a.mass, b.mass, hit.sticking, reaction)) continue;
            impulse(a, reaction, pipeline);
            impulse(b, reaction.negate(), pipeline);
        }
        impacts.clear();
    }

    static boolean complete(Vector3d normal, Vector3d relative, double mass, double otherMass,
                            boolean sticking, Vector3d impulse) {
        if (!(normal.dot(relative) < -1e-8)) return false;
        if (sticking) stick(relative, 0, mass, otherMass, impulse);
        else project(normal, relative, 0, mass, otherMass, impulse);
        return true;
    }

    static boolean mayHit(Vector3d from, Vector3d v, double dt, double radius) {
        double t = Math.clamp(-from.dot(v) / Math.max(1e-16, v.lengthSquared()), 0, dt);
        return Vector3d.lengthSquared(Math.fma(t, v.x, from.x), Math.fma(t, v.y, from.y),
                Math.fma(t, v.z, from.z)) <= radius * radius;
    }

    static void project(Vector3d n, Vector3d relativeVelocity, double time, double mass,
                        double obstacleMass, Vector3d result) {
        double reducedMass = 1 / (1 / mass + 1 / obstacleMass);
        result.set(n).mul(-n.dot(relativeVelocity) * (1 - time) * reducedMass);
    }

    static void stick(Vector3d relativeVelocity, double time, double mass, double obstacleMass, Vector3d result) {
        result.set(relativeVelocity).mul(-(1 - time) / (1 / mass + 1 / obstacleMass));
    }

    static double radius(ServerSubLevel body) {
        var pose = body.logicalPose();
        var b = body.getPlot().getBoundingBox();
        var c = pose.rotationPoint();
        var scale = pose.scale();
        // Bound the real shape around its pivot, not a contact's possibly smaller nominal planet.
        return Vector3d.length(Math.max(Math.abs(b.minX() - c.x), Math.abs(b.maxX() + 1 - c.x)) * scale.x,
                Math.max(Math.abs(b.minY() - c.y), Math.abs(b.maxY() + 1 - c.y)) * scale.y,
                Math.max(Math.abs(b.minZ() - c.z), Math.abs(b.maxZ() + 1 - c.z)) * scale.z);
    }
}
