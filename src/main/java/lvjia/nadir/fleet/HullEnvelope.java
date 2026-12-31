package lvjia.nadir.fleet;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import org.joml.Vector3dc;

/** Fits an orientation-independent sphere around the *current plot*, not the stock blueprint.
 * Sable already caches this block box and updates it when the player changes the vessel. */
final class HullEnvelope {
    static double radius(BoundingBox3ic box, Vector3dc center, double fallback) {
        if (box == null || box.minX() > box.maxX() || box.minY() > box.maxY() || box.minZ() > box.maxZ())
            return fallback;
        // Plot bounds are inclusive block coordinates. Use the outer face, not the last block centre.
        double x = Math.max(center.x() - box.minX(), box.maxX() + 1.0 - center.x());
        double y = Math.max(center.y() - box.minY(), box.maxY() + 1.0 - center.y());
        double z = Math.max(center.z() - box.minZ(), box.maxZ() + 1.0 - center.z());
        double radius = Math.sqrt(x*x + y*y + z*z);
        return Double.isFinite(radius) ? radius : fallback;
    }

    /** The target box is in its own Sable parent frame; nearby hulls may straddle a height band. */
    static boolean withinScan(BoundingBox3dc target, Vector3dc center, Vector3dc targetOffset, double hullRadius) {
        double x = center.x() - targetOffset.x(), y = center.y() - targetOffset.y(), z = center.z() - targetOffset.z();
        // Keep the existing sensor distance outside the hull, even after players extend it.
        double reach = 160 + hullRadius;
        return target.intersects(x - reach, y - reach, z - reach, x + reach, y + reach, z + reach);
    }

    private HullEnvelope() {}
}
