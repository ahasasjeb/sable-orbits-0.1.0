package lvjia.nadir.client;

import lvjia.nadir.network.OrbitFrame;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/** Full osculating ellipses for bound bodies and a numerical forecast for free flight. */
final class OrbitPrediction {
    private static final int STEP_SECONDS = 4;
    private static final int STEPS = 3600 / STEP_SECONDS;
    private static final int ORBIT_SAMPLES = 256;

    record Path(Celestial type, List<Vector3d> points) {}

    private static final class Particle {
        final Celestial type;
        final Celestial primary;
        final double mass;
        final Vector3d position;
        final Vector3d velocity;
        final List<Vector3d> points = new ArrayList<>();
        Particle parent;
        int lastStep = STEPS;
        int stride = 4;

        Particle(OrbitFrame.Body body) {
            type = body.type();
            primary = body.primary();
            mass = body.mass();
            position = new Vector3d(body.position());
            velocity = new Vector3d(body.velocity());
        }

        void prepare(EnumMap<Celestial, Particle> named) {
            points.add(new Vector3d(position));
            if (type == null || type == Celestial.SUN) return;
            parent = named.get(type == Celestial.ICE ? Celestial.SATURN : primary);
            if (primary != null && parent == null) return;
            Particle focus = parent == null ? named.get(Celestial.SUN) : parent;
            if (focus == null || focus == this) return;
            if (!type.fragment() && ellipse(focus)) {
                lastStep = 0;
                return;
            }
            double r2 = position.distanceSquared(focus.position);
            double frequency = Math.sqrt(OrbitMath.gravityFactor(r2, OrbitMath.SOLAR_G) * (mass + focus.mass));
            double period = Math.TAU / frequency;
            double span = type == Celestial.ICE ? period / 14 : period;
            lastStep = Math.clamp((int) Math.ceil(span / STEP_SECONDS), 1, STEPS);
            stride = Math.clamp(lastStep / 160, 1, 5);
        }

        // Fit the conic to the current relative state. Even a slow outer planet
        // gets a complete path, and thrust changes its apsides on the next frame.
        private boolean ellipse(Particle focus) {
            double mu = OrbitMath.SOLAR_G * (mass + focus.mass);
            Vector3d r = position.sub(focus.position, new Vector3d());
            Vector3d v = velocity.sub(focus.velocity, new Vector3d());
            double distance = r.length();
            Vector3d normal = r.cross(v, new Vector3d());
            if (distance == 0 || normal.lengthSquared() == 0 || mu <= 0) return false;
            double axis = 1 / (2 / distance - v.lengthSquared() / mu);
            Vector3d major = v.cross(normal, new Vector3d()).div(mu).fma(-1 / distance, r);
            double e = major.length();
            if (e >= 1 || !(axis > 0 && Double.isFinite(axis))) return false;
            if (e < 1e-12) major.set(r);
            major.normalize();
            Vector3d minor = normal.cross(major, new Vector3d()).normalize();
            double b = axis * Math.sqrt(1 - e * e);
            double initial = Math.atan2(r.dot(minor) / b, r.dot(major) / axis + e);
            double mean = initial - e * Math.sin(initial);
            for (int i = 1; i < ORBIT_SAMPLES; i++) {
                double anomaly = OrbitMath.eccentricAnomaly(mean + Math.TAU * i / ORBIT_SAMPLES, e);
                points.add(new Vector3d(focus.position).fma(axis * (Math.cos(anomaly) - e), major)
                        .fma(b * Math.sin(anomaly), minor));
            }
            points.add(new Vector3d(position));
            return true;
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
            Particle particle = new Particle(body);
            particles.add(particle);
            if (body.mass() == 0) {
                fragments.add(particle);
            } else {
                sources.add(particle);
                if (body.type() != null && !body.type().fragment()) named.put(body.type(), particle);
            }
        }
        for (Particle particle : particles) particle.prepare(named);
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
                double impulse = OrbitMath.impulseFactor(r2, a.mass, b.mass, dt, OrbitMath.SOLAR_G);
                a.velocity.fma(impulse / a.mass, delta);
                b.velocity.fma(-impulse / b.mass, delta);
            }
        }
        for (Particle fragment : fragments) {
            for (Particle source : sources) {
                source.position.sub(fragment.position, delta);
                double r2 = delta.lengthSquared();
                if (r2 < 1e-12) continue;
                fragment.velocity.fma(dt * OrbitMath.testParticleFactor(r2, source.mass, OrbitMath.SOLAR_G), delta);
            }
        }
    }

    private OrbitPrediction() {}
}
