package lvjia.nadir.fleet;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.EarthTerrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;

/** Only newly discovered planetary-preset ships need these larger terrain/companion clearances.
 * The powered patrol is an ellipse around its port, not a new planetary orbit. */
final class FleetLanes {
    // Same original launch box (+/-12, +/-8, +/-12), circumscribed, with a small patrol margin.
    static final double LAUNCH_RADIUS = Math.sqrt(12 * 12 + 8 * 8 + 12 * 12);
    private static final double MARGIN = LAUNCH_RADIUS + 3;

    record Shell(double inner, double outer) {}

    private static final EnumMap<Celestial, List<Shell>> SHELLS = shells();

    static List<Shell> companions(Celestial body) { return SHELLS.get(body); }

    static double bodyRadius(Celestial body) {
        // Both the swept atmosphere and the physical terrain must fit. Earth has relief beyond its width.
        return Math.sqrt(3) * (body.width() * .5 + (body == Celestial.EARTH ? EarthTerrain.RELIEF : 0)) + 2;
    }

    private static EnumMap<Celestial, List<Shell>> shells() {
        var result = new EnumMap<Celestial, List<Shell>>(Celestial.class);
        for (var primary : Celestial.values()) {
            var lanes = new ArrayList<Shell>();
            for (var moon : Celestial.values()) {
                if (moon.primary != primary) continue;
                double a = moon.planetaryAxis(), e = moon.eccentricity(), r = bodyRadius(moon);
                lanes.add(new Shell(a * (1 - e) - r, a * (1 + e) + r));
            }
            // Both sampled Saturn ringlets, including their eccentricity and fragment hulls.
            if (primary == Celestial.SATURN) lanes.add(new Shell(92, 146));
            lanes.sort(Comparator.comparingDouble(Shell::inner));
            result.put(primary, List.copyOf(lanes));
        }
        return result;
    }

    // Project the rotating grid onto its radial unit vector: tangential displacement cancels.
    // All formation members share the same ellipse, even before they are individually discovered.
    static double inner(FleetRoute route, double radius) {
        double e = route.eccentricity();
        return radius * (Math.sqrt(1 - e * e) - e) - (route.formation() == 0 ? 0 : 28);
    }

    static double outer(FleetRoute route, double radius) {
        double radial = radius * (1 + route.eccentricity()) +
                (route.formation() == 0 ? 0 : Math.hypot(28, 69));
        return Math.hypot(radial, route.weave());
    }

    private static double beyond(FleetRoute route, double surface) {
        double e = route.eccentricity();
        return Math.ceil((surface + MARGIN + (route.formation() == 0 ? 0 : 28))
                / (Math.sqrt(1 - e * e) - e));
    }

    static FleetRoute clear(FleetRoute route, double actualPrimaryRadius) {
        double surface = Math.max(bodyRadius(route.primary()), actualPrimaryRadius);
        if (route.second() != null) surface = Math.max(surface, bodyRadius(route.second()));
        double radius = Math.max(route.radius(), beyond(route, surface));
        var first = companions(route.primary());
        var second = route.second() == null ? List.<Shell>of() : companions(route.second());
        // Merge the two already sorted lists. Moving the lane outward cannot hit earlier shells.
        int i = 0, j = 0;
        while (i < first.size() || j < second.size()) {
            var shell = j == second.size() || i < first.size() && first.get(i).inner <= second.get(j).inner
                    ? first.get(i++) : second.get(j++);
            if (inner(route, radius) > shell.outer + MARGIN ||
                    outer(route, radius) < shell.inner - MARGIN) continue;
            radius = Math.max(radius, beyond(route, shell.outer));
        }
        return route.withRadius(radius);
    }

    private FleetLanes() {}
}
