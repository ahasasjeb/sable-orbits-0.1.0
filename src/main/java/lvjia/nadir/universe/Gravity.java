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
        final boolean satellite;

        Node(ServerSubLevel body, double mass, Vector3d center, Celestial type) {
            this.body = body;
            this.center = center;
            this.mass = mass;
            radius = 0;
            left = right = null;
            satellite = type == Celestial.SATELLITE;
        }

        Node(Node left, Node right) {
            this.left = left;
            this.right = right;
            body = null;
            satellite = false;
            mass = left.mass + right.mass;
            center = left.center.lerp(right.center, right.mass / mass, new Vector3d());
            double dl = center.distance(left.center);
            double dr = center.distance(right.center);
            radius = Math.max(dl + left.radius, dr + right.radius);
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
        List<Node> nodes = new ArrayList<>(bodies.size());
        List<ServerSubLevel> fragments = new ArrayList<>();
        for (ServerSubLevel body : bodies) {
            if (body.isRemoved() || body.getMassTracker().isInvalid() || !OrbitalSpace.active(body)) continue;
            double mass = body.getMassTracker().getMass();
            if (!(mass > 0 && Double.isFinite(mass))) continue;
            Celestial type = solar == null ? null : solar.typeOf(body);
            if (type != null && type.fragment() && !type.belt()) {
                fragments.add(body);
            } else {
                Vector3d center = Nadir.center(body);
                if (!center.isFinite()) continue;
                Node node = new Node(body, mass, center, type);
                nodes.add(node);
            }
        }
        if (nodes.size() <= DIRECT_LIMIT) {
            for (int i = 0; i < nodes.size(); i++) {
                for (int j = i + 1; j < nodes.size(); j++) pair(nodes.get(i), nodes.get(j));
            }
        } else {
            build(nodes).distribute();
        }
        if (solar != null) solar.fastContacts.begin(solar.hasSatellites());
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
            OrbitalSpace.global(body, center);
            testParticleKick(nodes, center, impulse.zero());
            apply(body, impulse.mul(mass), mass, pipeline, solar);
        }
        if (solar != null) solar.fastContacts.finish(pipeline, dt);
    }

    private void testParticleKick(List<Node> sources, Vector3d position, Vector3d velocity) {
        for (Node source : sources) {
            source.center.sub(position, delta);
            double r2 = delta.lengthSquared();
            if (!(r2 >= 1e-12 && Double.isFinite(r2))) continue;
            velocity.fma(dt * OrbitMath.testParticleFactor(r2, source.mass, gravity), delta);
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
        if ((a.left != null || b.left != null) && size * size > 0.01 * r2) {
            if (b.left == null || a.left != null && a.radius > b.radius) {
                pair(a.left, b);
                pair(a.right, b);
            } else {
                pair(a, b.left);
                pair(a, b.right);
            }
        } else if (r2 >= 1e-12 && Double.isFinite(r2)) {
            delta.mul(OrbitMath.impulseFactor(r2, a.mass, b.mass, dt, gravity));
            a.impulse.add(delta);
            b.impulse.sub(delta);
        }
    }
}
