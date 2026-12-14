package dev.sableorbits;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A symmetric tree walk: distant groups receive equal and opposite impulses. */
final class Gravity {
    private static final int DIRECT_LIMIT = 96;
    private static final Vector3d ZERO = new Vector3d();

    private static final class Node {
        final ServerSubLevel body;
        final Vector3d center;
        final Vector3d impulse = new Vector3d();
        final double mass;
        final double radius;
        final Node left, right;

        Node(ServerSubLevel body, double mass, Vector3d center) {
            this.body = body;
            this.center = center;
            this.mass = mass;
            radius = 0;
            left = right = null;
        }

        Node(Node left, Node right) {
            this.left = left;
            this.right = right;
            body = null;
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

    Gravity(double dt, double gravity) {
        this.dt = dt;
        this.gravity = gravity;
    }

    void step(List<ServerSubLevel> bodies, PhysicsPipeline pipeline, SolarSystem solar) {
        List<Node> nodes = new ArrayList<>(bodies.size());
        for (ServerSubLevel body : bodies) {
            if (body.isRemoved() || body.getMassTracker().isInvalid()) continue;
            double mass = body.getMassTracker().getMass();
            Vector3d center = SableOrbits.center(body);
            if (mass > 0 && Double.isFinite(mass) && center.isFinite()) nodes.add(new Node(body, mass, center));
        }
        if (nodes.size() <= DIRECT_LIMIT) {
            for (int i = 0; i < nodes.size(); i++) {
                for (int j = i + 1; j < nodes.size(); j++) pair(nodes.get(i), nodes.get(j));
            }
        } else {
            build(nodes).distribute();
        }
        if (solar != null) {
            for (Node host : nodes) {
                Celestial type = solar.member(host.body);
                if (type == null || type.localGravity(0) == 0) continue;
                for (Node neighbor : nodes) {
                    double r2 = host.center.distanceSquared(neighbor.center);
                    double local = type.localGravity(r2);
                    if (local == 0 || r2 < 1e-12) continue;
                    neighbor.center.sub(host.center, delta);
                    delta.mul(OrbitMath.impulseFactor(r2, host.mass, neighbor.mass, dt, local));
                    host.impulse.add(delta);
                    neighbor.impulse.sub(delta);
                }
            }
        }
        for (Node node : nodes) {
            if (!node.impulse.isFinite() || node.impulse.lengthSquared() < 1e-24) continue;
            if (solar != null) solar.carryImpulse(node.body, node.impulse, node.mass);
            node.body.logicalPose().transformNormalInverse(node.impulse);
            pipeline.applyLinearAndAngularImpulse(node.body, node.impulse, ZERO, true);
        }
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
            delta.mul(OrbitMath.impulseFactor(r2, a.mass, b.mass, dt, gravity));
            a.impulse.add(delta);
            b.impulse.sub(delta);
        }
    }
}
