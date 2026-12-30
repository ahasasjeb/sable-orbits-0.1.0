package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A symmetric tree walk: distant groups receive equal and opposite impulses. */
public final class Gravity {
    private static final int DIRECT_LIMIT = 96;
    private static final Vector3d ZERO = new Vector3d();

    private static final class Node {
        final ServerSubLevel body;
        final Vector3d center;
        final Vector3d impulse = new Vector3d();
        final double mass;
        final double radius;
        final Node left, right;
        final Celestial localSource;
        final boolean planet, satellite;

        Node(ServerSubLevel body, double mass, Vector3d center, Celestial type, SystemScale scale) {
            this.body = body;
            this.center = center;
            this.mass = mass;
            radius = 0;
            left = right = null;
            satellite = type == Celestial.SATELLITE;
            planet = type != null && type.side > 0;
            localSource = type != null && type.localGravity(0, scale) != 0 ? type : null;
        }

        Node(Node left, Node right) {
            this.left = left;
            this.right = right;
            body = null;
            localSource = null;
            satellite = false;
            planet = left.planet;
            mass = left.mass + right.mass;
            center = left.center.lerp(right.center, right.mass / mass, new Vector3d());
            radius = Math.max(center.distance(left.center) + left.radius, center.distance(right.center) + right.radius);
        }

        void distribute() {
            if (body != null) return;
            left.impulse.fma(left.mass / mass, impulse);
            right.impulse.fma(right.mass / mass, impulse);
            left.distribute();
            right.distribute();
        }
    }

    private final double dt;
    private final double gravity;
    private final Vector3d delta = new Vector3d();

    public Gravity(double dt, double gravity) {
        this.dt = dt;
        this.gravity = gravity;
    }

    public void step(List<ServerSubLevel> bodies, PhysicsPipeline pipeline, SolarSystem solar) {
        var scale = solar == null ? SystemScale.LEGACY : solar.scale();
        List<Node> nodes = new ArrayList<>(bodies.size());
        List<ServerSubLevel> fragments = new ArrayList<>();
        for (ServerSubLevel body : bodies) {
            if (body.isRemoved() || body.getMassTracker().isInvalid()) continue;
            double mass = body.getMassTracker().getMass();
            if (!(mass > 0 && Double.isFinite(mass))) continue;
            Celestial type = solar == null ? null : solar.typeOf(body);
            if (type != null && type.fragment() && !type.belt()) {
                fragments.add(body);
            } else {
                Vector3d center = Nadir.center(body);
                if (!center.isFinite()) continue;
                Node node = new Node(body, mass, center, type, scale);
                nodes.add(node);
            }
        }
        if (nodes.size() <= DIRECT_LIMIT) {
            for (int i = 0; i < nodes.size(); i++) {
                for (int j = i + 1; j < nodes.size(); j++) pair(nodes.get(i), nodes.get(j));
            }
        } else {
            // A group can only share one gravity constant. Keep massive presets
            // separate from player builds and mineable bodies in the tree.
            List<Node> planets = new ArrayList<>();
            List<Node> others = new ArrayList<>();
            for (Node node : nodes) (node.planet ? planets : others).add(node);
            if (planets.isEmpty() || others.isEmpty()) {
                build(nodes).distribute();
            } else {
                Node large = build(planets);
                Node small = build(others);
                pair(large, small);
                large.distribute();
                small.distribute();
            }
        }
        for (Node host : nodes) {
            if (host.localSource == null) continue;
            for (Node neighbor : nodes) {
                double r2 = host.center.distanceSquared(neighbor.center);
                double local = host.localSource.localGravity(r2, scale);
                if (local == 0 || r2 < 1e-12) continue;
                neighbor.center.sub(host.center, delta);
                delta.mul(OrbitMath.impulseFactor(r2, host.mass, neighbor.mass, dt, local));
                host.impulse.add(delta);
                neighbor.impulse.sub(delta);
            }
        }
        for (Node node : nodes) {
            if (node.satellite)
                solar.guide(node.body, node.center, node.mass, node.impulse, pipeline, dt);
            apply(node.body, node.impulse, node.mass, pipeline, solar);
        }
        Vector3d center = new Vector3d();
        Vector3d impulse = new Vector3d();
        for (ServerSubLevel body : fragments) {
            double mass = body.getMassTracker().getMass();
            body.logicalPose().transformPosition(center.set(body.getMassTracker().getCenterOfMass()));
            testParticleKick(nodes, center, impulse.zero(), scale);
            apply(body, impulse.mul(mass), mass, pipeline, solar);
        }
    }

    private void testParticleKick(List<Node> sources, Vector3d position, Vector3d velocity, SystemScale scale) {
        for (Node source : sources) {
            source.center.sub(position, delta);
            double r2 = delta.lengthSquared();
            if (!(r2 >= 1e-12 && Double.isFinite(r2))) continue;
            double g = source.planet ? OrbitMath.PLANET_G : gravity;
            if (source.localSource != null) g += source.localSource.localGravity(r2, scale);
            velocity.fma(dt * OrbitMath.testParticleFactor(r2, source.mass, g), delta);
        }
    }

    private static void apply(ServerSubLevel body, Vector3d impulse, double mass,
                              PhysicsPipeline pipeline, SolarSystem solar) {
        if (!impulse.isFinite()) return;
        if (solar != null) solar.carryImpulse(body, impulse, mass, pipeline);
        if (impulse.lengthSquared() == 0) return;
        body.logicalPose().transformNormalInverse(impulse);
        pipeline.applyLinearAndAngularImpulse(body, impulse, ZERO, true);
    }

    private Node build(List<Node> nodes) {
        if (nodes.size() == 1) return nodes.getFirst();
        Vector3d min = new Vector3d(nodes.getFirst().center);
        Vector3d max = new Vector3d(min);
        for (Node node : nodes) {
            min.min(node.center);
            max.max(node.center);
        }
        int axis = max.sub(min).maxComponent();
        nodes.sort(Comparator.comparingDouble(node -> node.center.get(axis)));
        int mid = nodes.size() / 2;
        Node left = build(nodes.subList(0, mid));
        Node right = build(nodes.subList(mid, nodes.size()));
        pair(left, right);
        return new Node(left, right);
    }

    private void pair(Node a, Node b) {
        b.center.sub(a.center, delta);
        double r2 = delta.lengthSquared();
        double size = a.radius + b.radius;
        if (size * size > 0.16 * r2) {
            if (a.radius > b.radius) {
                pair(a.left, b);
                pair(a.right, b);
            } else {
                pair(a, b.left);
                pair(a, b.right);
            }
        } else if (r2 >= 1e-12 && Double.isFinite(r2)) {
            double g = a.planet || b.planet ? OrbitMath.PLANET_G : gravity;
            delta.mul(OrbitMath.impulseFactor(r2, a.mass, b.mass, dt, g));
            a.impulse.add(delta);
            b.impulse.sub(delta);
        }
    }
}
