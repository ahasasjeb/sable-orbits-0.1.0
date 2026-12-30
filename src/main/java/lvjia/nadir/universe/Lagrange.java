package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.OrbitMath.State;
import org.joml.Vector3d;

import java.util.Locale;

/** Instantaneous Sun–planet reference points in a rotating, expanding orbital frame. */
public enum Lagrange {
    L1(0), L2(0), L3(0), L4(Math.PI / 3), L5(-Math.PI / 3);

    public final double angle;

    Lagrange(double angle) {
        this.angle = angle;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public State locate(PhysicsPipeline pipeline, ServerSubLevel sun, ServerSubLevel planet, Celestial localHost, SystemScale layout) {
        Vector3d origin = Nadir.center(sun);
        Vector3d drift = pipeline.getLinearVelocity(sun, new Vector3d());
        Vector3d separation = Nadir.center(planet).sub(origin);
        Vector3d motion = pipeline.getLinearVelocity(planet, new Vector3d()).sub(drift);
        double r2 = separation.lengthSquared();
        if (r2 < 1e-12 || separation.cross(motion, new Vector3d()).lengthSquared() < 1e-24) return null;
        State relative = new State(separation, motion);
        if (angle != 0) {
            relative = relative.rotated(angle);
        } else {
            double scale = collinear(r2, sun.getMassTracker().getMass(), planet.getMassTracker().getMass(), localHost, layout);
            separation.mul(scale);
            motion.mul(scale);
        }
        return new State(relative.position().add(origin), relative.velocity().add(drift));
    }

    // Solve along the line from the Sun (x=0) to the planet (x=1). Use the
    // same softening and near-planet gravity as a free test block in Gravity.
    private double collinear(double r2, double sunMass, double planetMass, Celestial host, SystemScale layout) {
        double low = this == L3 ? -2 : 0;
        double high = this == L3 ? 0 : 1;
        if (this == L2) {
            low = 1;
            high = 2;
        }
        double mass = sunMass + planetMass;
        double barycenter = planetMass / mass;
        double rate2 = coefficient(r2, mass, host, layout);
        for (int i = 0; i < 52; i++) {
            double x = (low + high) * 0.5;
            double dx = x - 1;
            double balance = (x - barycenter) * rate2
                    - x * coefficient(r2 * x * x, sunMass, Celestial.SUN, layout)
                    - dx * coefficient(r2 * dx * dx, planetMass, host, layout);
            if (balance > 0) high = x;
            else low = x;
        }
        return (low + high) * 0.5;
    }

    private static double coefficient(double r2, double mass, Celestial host, SystemScale layout) {
        double gravity = OrbitMath.PLANET_G + host.localGravity(r2, layout);
        return mass * OrbitMath.gravityFactor(r2, gravity);
    }
}
