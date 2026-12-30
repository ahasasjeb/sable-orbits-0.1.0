package lvjia.nadir.client;

import lvjia.nadir.network.OrbitFrame;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.SystemScale;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/** Client-side leapfrog integration on copies of a server frame. */
final class OrbitPrediction {
    private static final int STEP_SECONDS = 4;
    private static final int STEPS = 3600 / STEP_SECONDS;

    record Path(Celestial type, List<Vector3d> points) {}

    private static final class Particle {
        final Celestial type;
        final Celestial gravitySource;
        final SystemScale scale;
        final double mass;
        final Vector3d position;
        final Vector3d velocity;
        final List<Vector3d> points = new ArrayList<>();
        Particle parent;
        int lastStep = STEPS;
        int stride = 4;

        Particle(OrbitFrame.Body body, SystemScale scale) {
            this.scale = scale;
            type = body.type();
            gravitySource = type != null && type.localGravity(0, scale) > 0 ? type : null;
            mass = body.mass();
            position = new Vector3d(body.position());
            velocity = new Vector3d(body.velocity());
        }

        void prepare(EnumMap<Celestial, Particle> named) {
            if (type == null || type == Celestial.SUN) return;
            parent = named.get(type == Celestial.ICE ? Celestial.SATURN : type.primary);
            Particle focus = parent == null ? named.get(Celestial.SUN) : parent;
            if (focus == null) return;
            // Estimate a period only to limit overdraw. All positions come from the integration.
            double r2 = position.distanceSquared(focus.position);
            double gravity = OrbitMath.pairGravity(type, focus.type);
            if (focus.gravitySource != null) gravity += focus.gravitySource.localGravity(r2, scale);
            double frequency = Math.sqrt(OrbitMath.gravityFactor(r2, gravity) * (mass + focus.mass));
            double period = Math.TAU / frequency;
            double span = type == Celestial.ICE ? period / 14 : period;
            lastStep = Math.clamp((int) Math.ceil(span / STEP_SECONDS), 1, STEPS);
            stride = Math.clamp(lastStep / 160, 1, 5);
        }

        void sample(int step) {
            if (step > lastStep || (step % stride != 0 && step != lastStep)) return;
            Vector3d point = new Vector3d(position);
            // In a moon's local view subtract the motion of its host, keeping its
            // present position as the origin. Planet paths use world coordinates.
            if (parent != null) point.sub(parent.position).add(parent.points.getFirst());
            points.add(point);
        }
    }

    static List<Path> calculate(OrbitFrame frame) {
        var named = new EnumMap<Celestial, Particle>(Celestial.class);
        List<Particle> particles = new ArrayList<>();
        List<Particle> sources = new ArrayList<>();
        List<Particle> fragments = new ArrayList<>();
        Vector3d delta = new Vector3d();
        for (var body : frame.bodies()) {
            if (!body.position().isFinite() || !body.velocity().isFinite()) continue;
            Particle particle = new Particle(body, frame.scale());
            particles.add(particle);
            if (body.mass() == 0) {
                fragments.add(particle);
            } else {
                sources.add(particle);
                if (body.type() != null && !body.type().fragment()) named.put(body.type(), particle);
            }
        }
        for (Particle particle : particles) {
            particle.prepare(named);
            particle.points.add(new Vector3d(particle.position));
        }
        kick(sources, fragments, delta, STEP_SECONDS * 0.5);
        for (int step = 1; step <= STEPS; step++) {
            for (Particle particle : particles) particle.position.fma(STEP_SECONDS, particle.velocity);
            for (Particle particle : particles) particle.sample(step);
            if (step < STEPS) kick(sources, fragments, delta, STEP_SECONDS);
        }
        return particles.stream().map(p -> new Path(p.type, p.points)).toList();
    }

    private static void kick(List<Particle> sources, List<Particle> fragments, Vector3d delta, double dt) {
        for (int i = 0; i < sources.size(); i++) {
            Particle a = sources.get(i);
            for (int j = i + 1; j < sources.size(); j++) {
                Particle b = sources.get(j);
                b.position.sub(a.position, delta);
                double r2 = delta.lengthSquared();
                if (r2 < 1e-12) continue;
                double gravity = OrbitMath.pairGravity(a.type, b.type);
                if (a.gravitySource != null) gravity += a.gravitySource.localGravity(r2, a.scale);
                if (b.gravitySource != null) gravity += b.gravitySource.localGravity(r2, b.scale);
                double impulse = OrbitMath.impulseFactor(r2, a.mass, b.mass, dt, gravity);
                a.velocity.fma(impulse / a.mass, delta);
                b.velocity.fma(-impulse / b.mass, delta);
            }
        }
        for (Particle fragment : fragments) {
            for (Particle source : sources) {
                source.position.sub(fragment.position, delta);
                double r2 = delta.lengthSquared();
                if (r2 < 1e-12) continue;
                double gravity = OrbitMath.pairGravity(fragment.type, source.type);
                if (source.gravitySource != null) gravity += source.gravitySource.localGravity(r2, source.scale);
                fragment.velocity.fma(dt * OrbitMath.testParticleFactor(r2, source.mass, gravity), delta);
            }
        }
    }

    private OrbitPrediction() {}
}
