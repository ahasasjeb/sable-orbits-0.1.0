package dev.sableorbits.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.universe.BeltData;
import dev.sableorbits.universe.Celestial;
import dev.sableorbits.universe.FragmentPieces;
import dev.sableorbits.universe.Fragments;
import dev.sableorbits.universe.SolarSystem;
import dev.sableorbits.universe.WaterPlanet;
import org.joml.Intersectiond;
import org.joml.Quaterniond;
import org.joml.Vector2d;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Server-thread occluders for both the radio and the collectors. Rebuilt once per sample. */
public final class Sight {
    private record Body(UUID id, Vector3d center, Quaterniond orientation, double half,
                        List<Fragments.Piece> parts, long mask) {}
    private final List<Body> solids = new ArrayList<>();
    private final Vector3d a = new Vector3d(), b = new Vector3d();
    private Collection<BeltData.Rock> belt = List.of();
    private final Vector3d star = new Vector3d(), axis = new Vector3d(), anchor = new Vector3d();
    private double inner;
    private final Vector2d hit = new Vector2d();
    private long frame = Long.MIN_VALUE;

    public void sample(SolarSystem system, ServerSubLevelContainer container) {
        long tick = container.getLevel().getGameTime() / 4;
        if (tick == frame) return;
        frame = tick;
        solids.clear();
        belt = system.dormant();
        var sun = system.sun(container);
        if (sun != null) star.set(SableOrbits.center(sun));
        double nearest = Double.POSITIVE_INFINITY;
        for (var rock : belt) {
            nearest = Math.min(nearest, rock.anchor(anchor).distanceSquared(star));
        }
        inner = Math.max(0, Math.sqrt(nearest) - Fragments.MAX_RADIUS);
        inner *= inner;
        for (ServerSubLevel body : container.getAllSubLevels()) {
            Celestial type = system.typeOf(body);
            if (type == null || type == Celestial.SATELLITE || body.isRemoved()) continue;
            int side = type == Celestial.WATER ? WaterPlanet.side(body) : type.side;
            var pose = body.logicalPose();
            var rotation = new Quaterniond(pose.orientation());
            var center = Celestial.center(body, pose, Math.max(side, 1));
            if (side > 0) {
                solids.add(new Body(body.getUniqueId(), center, rotation, side / 2.0, null, 0));
            } else {
                // Transform each ray into the plot frame once, not every block into world space.
                long mask = FragmentPieces.mask(body, type);
                if (mask == 0) continue;
                var parts = Fragments.shape(type, body.getUniqueId());
                solids.add(new Body(body.getUniqueId(), center, rotation, 0, parts, mask));
            }
        }
    }

    public boolean clear(Vector3d from, Vector3d to, UUID ignore) {
        for (var body : solids) {
            if (body.id.equals(ignore)) continue;
            double r = body.parts == null ? body.half * Math.sqrt(3) : Fragments.MAX_RADIUS;
            Vector3d c = body.center;
            if (Math.max(from.x, to.x) < c.x - r || Math.min(from.x, to.x) > c.x + r
                    || Math.max(from.z, to.z) < c.z - r || Math.min(from.z, to.z) > c.z + r
                    || Math.max(from.y, to.y) < c.y - r || Math.min(from.y, to.y) > c.y + r) continue;
            body.orientation.transformInverse(a.set(from).sub(c));
            body.orientation.transformInverse(b.set(to).sub(c));
            if (body.parts == null ? intersects(a, b, body.half, hit) : hitsPieces(body.parts, body.mask)) return false;
        }
        // The sphere containing both ends of most Earth links lies inside
        // the belt. Only resolve individual blocks on rays close to a rock.
        if (from.distanceSquared(star) < inner && to.distanceSquared(star) < inner) return true;
        to.sub(from, axis);
        double length2 = Math.max(axis.lengthSquared(), 1e-16);
        for (var rock : belt) {
            if (rock.id().equals(ignore)) continue;
            rock.anchor(anchor);
            anchor.sub(from, a);
            double t = Math.clamp(a.dot(axis) / length2, 0, 1);
            if (a.fma(-t, axis).lengthSquared() > Fragments.MAX_RADIUS * Fragments.MAX_RADIUS) continue;
            rock.rotation().transformInverse(a.set(from).sub(anchor));
            rock.rotation().transformInverse(b.set(to).sub(anchor));
            if (hitsPieces(Fragments.shape(rock.type(), rock.id()), rock.pieces())) return false;
        }
        return true;
    }

    private boolean hitsPieces(List<Fragments.Piece> parts, long mask) {
        for (int i = 0; i < parts.size(); i++) {
            if ((mask & (1L << i)) == 0) continue;
            var p = parts.get(i).offset();
            if (Intersectiond.intersectLineSegmentAab(a.x, a.y, a.z, b.x, b.y, b.z,
                    p.getX() - 0.5, p.getY() - 0.5, p.getZ() - 0.5,
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, hit) != Intersectiond.OUTSIDE) return true;
        }
        return false;
    }

    static boolean intersects(Vector3d a, Vector3d b, double h, Vector2d hit) {
        return Intersectiond.intersectLineSegmentAab(a.x, a.y, a.z, b.x, b.y, b.z,
                -h, -h, -h, h, h, h, hit) != Intersectiond.OUTSIDE;
    }
}
