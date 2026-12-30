package lvjia.nadir.fleet;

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

    private HullEnvelope() {}
}
