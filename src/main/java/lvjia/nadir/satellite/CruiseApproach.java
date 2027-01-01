package lvjia.nadir.satellite;

import lvjia.nadir.universe.Fragments;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

/** A speed request, not a velocity edit. The ordinary paid, force-limited engine does the braking. */
final class CruiseApproach {
    private static final double TERMINAL = 12, REACTION = .2;
    private final Vector3d wanted = new Vector3d(), relative = new Vector3d(), motion = new Vector3d();
    private final Vector3d reference = new Vector3d(), start = new Vector3d();
    private double limit, ratio;
    private boolean constrained;

    void sample(SolarSystem solar, SolarSystem.Contact self, SolarSystem.Contact target, String mission,
                Vector3d command, double speed) {
        constrained = false;
        boolean vector = mission.equals("velocity");
        if (vector ? command.lengthSquared() <= 48 * 48 : speed <= 48
                || !(mission.equals("rendezvous") || mission.equals("waypoint"))) return;
        if (vector) wanted.set(command);
        else {
            wanted.set(target != null ? target.center() : command).sub(self.center());
            if (wanted.lengthSquared() < 1e-12) return;
            wanted.normalize(speed);
            if (target != null) wanted.add(target.velocity());
        }
        // Leave authority for gravity, imperfect alignment and tracking error.
        double deceleration = .5 * Math.min(16, StationKeeping.MAX_FORCE / self.mass());
        ratio = 1;
        for (var other : solar.readings().values()) {
            if (!other.id().equals(self.id()))
                consider(self, other.center(), other.velocity(), other.radius(), deceleration);
        }
        // This radial broad phase only skips a provably distant belt. Never wake a plot here.
        double horizon = Math.max(wanted.length(), self.velocity().length()) / deceleration + 2;
        if (solar.dormantMayApproach(self.center(), wanted, self.radius() + Fragments.MAX_RADIUS + 32, horizon)
                || solar.dormantMayApproach(self.center(), self.velocity(), self.radius() + Fragments.MAX_RADIUS + 32, horizon)) {
            for (var rock : solar.dormant())
                consider(self, rock.anchor(start), rock.velocity(), Fragments.MAX_RADIUS, deceleration);
        }
    }

    private void consider(SolarSystem.Contact self, Vector3d obstacle, Vector3d obstacleVelocity, double radius, double a) {
        relative.set(self.center()).sub(obstacle);
        double hull = radius + self.radius() + 2;
        double safe = speedLimit(relative.length() - hull, a);
        motion.set(wanted).sub(obstacleVelocity);
        double requested = motion.length();
        if (!(requested > safe) || safe >= ratio * requested) return;
        // A nearby body *behind* the ship is not a reason to stay at terminal speed on departure.
        if (!incoming(relative, motion, hull)
                && !incoming(relative, start.set(self.velocity()).sub(obstacleVelocity), hull)) return;
        ratio = safe / requested;
        limit = safe;
        reference.set(obstacleVelocity);
        constrained = true;
    }

    static boolean incoming(Vector3d position, Vector3d velocity, double radius) {
        double speed2 = velocity.lengthSquared();
        double dot = position.dot(velocity);
        if (!(dot < 0 && speed2 > 1e-12)) return false;
        // Distance from an infinite forward ray (not the old fixed four-second radar).
        // Evaluate the difference vector directly to avoid cancellation on million-block rays.
        double time = -dot / speed2;
        return Vector3d.lengthSquared(Math.fma(time,velocity.x,position.x),
                Math.fma(time,velocity.y,position.y), Math.fma(time,velocity.z,position.z)) <= radius * radius;
    }

    static double speedLimit(double gap, double a) {
        double reaction = a * REACTION;
        return Math.max(TERMINAL, Math.sqrt(TERMINAL * TERMINAL + reaction * reaction
                + 2 * a * Math.max(0, gap - 24)) - reaction);
    }

    void limit(Vector3d desired, Vector3d targetVelocity) {
        if (!constrained) return;
        motion.set(desired);
        if (targetVelocity != null) motion.add(targetVelocity);
        motion.sub(reference);
        if (motion.lengthSquared() <= limit * limit) return;
        desired.set(motion).normalize(limit).add(reference);
        if (targetVelocity != null) desired.sub(targetVelocity);
    }
}
