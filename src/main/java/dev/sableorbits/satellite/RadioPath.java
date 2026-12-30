package dev.sableorbits.satellite;

import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/** Shortest viable route. Nodes represent distinct satellites, not listening computers. */
final class RadioPath {
    static final int RANGE = 8192;
    static final int MAX_RELAYS = 6;
    record Node(Vector3d position, PowerBus power) {}
    private record Hop(Vector3d position, Hop previous, PowerBus power, int depth) {}

    static List<PowerBus> find(Vector3d from, Vector3d to, Supplier<List<Node>> candidates, double cost,
                               BiPredicate<Vector3d, Vector3d> clear) {
        if (reachable(from, to, clear)) return List.of();
        double maxDistance = (MAX_RELAYS + 1.0) * RANGE;
        if (from.distanceSquared(to) > maxDistance * maxDistance) return null;
        // Only build the relay list when a direct link has actually failed.
        var repeaters = candidates.get();
        if (repeaters.isEmpty()) return null;
        var queue = new ArrayDeque<Hop>();
        queue.add(new Hop(from, null, null, 0));
        boolean[] visited = new boolean[repeaters.size()];
        while (!queue.isEmpty()) {
            Hop current = queue.remove();
            for (int i = 0; i < visited.length; i++) {
                if (visited[i]) continue;
                Node node = repeaters.get(i);
                if (node.power.charge < cost || !reachable(current.position, node.position, clear)) continue;
                visited[i] = true;
                var next = new Hop(node.position, current, node.power, current.depth + 1);
                if (reachable(node.position, to, clear)) {
                    // Construct a single route, in sender-to-receiver order.
                    var route = new ArrayList<PowerBus>(next.depth);
                    for (Hop hop = next; hop.previous != null; hop = hop.previous) route.add(hop.power);
                    return route.reversed();
                }
                if (next.depth < MAX_RELAYS) queue.add(next);
            }
        }
        return null;
    }

    private static boolean reachable(Vector3d a, Vector3d b, BiPredicate<Vector3d, Vector3d> clear) {
        return a.distanceSquared(b) <= RANGE * RANGE && clear.test(a, b);
    }
}
