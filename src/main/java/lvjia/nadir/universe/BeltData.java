package lvjia.nadir.universe;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class BeltData extends SavedData {
    static final int MAIN_COUNT = 1_413;
    // JPL SBDB, 2026-12-15: 6,205 TNOs with semimajor axes in [30, 50] AU.
    static final int KUIPER_COUNT = 621;
    private static final Logger LOG = LogUtils.getLogger();
    private static final Celestial[] BELTS = {Celestial.ASTEROID, Celestial.KUIPER};
    private static final int RECORD_BYTES = 2 * Long.BYTES + 16 * Double.BYTES + Long.BYTES;

    public record Rock(UUID id, Celestial type, Vector3d position, Vector3d velocity, Quaterniond rotation,
                Vector3d spin, Vector3d anchorOffset, long pieces) {
        public Vector3d anchor(Vector3d dest) {
            if (anchorOffset.x == 0 && anchorOffset.y == 0 && anchorOffset.z == 0) return dest.set(position);
            return rotation.transform(dest.set(anchorOffset)).add(position);
        }
    }

    final Map<UUID, Rock> dormant = LinkedHashMap.newLinkedHashMap(MAIN_COUNT + KUIPER_COUNT);
    private long lastTick;
    // A missing marker means the already saved geometry/velocities are from PR16 or earlier.
    // Switch only at the start of one-shot generation, never just because a save was loaded.
    SystemScale scale = SystemScale.LEGACY;

    void startNewSystem() {
        scale = SystemScale.EXPANDED;
        setDirty();
    }

    // The COM-space envelope is measured in the same synchronous sweep as position/velocity
    // integration. Its origin is a copy, not the sun's live pose.
    private final Vector3d boundsOrigin = new Vector3d();
    private double minRadius2, maxRadius2, maxSpeed2;
    private double innerRadius, outerRadius, maxSpeed;
    private boolean boundsValid;

    private void beginBounds(Vector3d center) {
        boundsOrigin.set(center);
        minRadius2 = Double.POSITIVE_INFINITY;
        maxRadius2 = maxSpeed2 = 0;
        boundsValid = center.isFinite();
    }

    private void includeInBounds(Rock rock) {
        if (!boundsValid) return;
        double r2 = rock.position.distanceSquared(boundsOrigin);
        double v2 = rock.velocity.lengthSquared();
        if (!Double.isFinite(r2) || !Double.isFinite(v2)) {
            boundsValid = false;
            return;
        }
        minRadius2 = Math.min(minRadius2, r2);
        maxRadius2 = Math.max(maxRadius2, r2);
        maxSpeed2 = Math.max(maxSpeed2, v2);
    }

    private void finishBounds() {
        if (!boundsValid || !Double.isFinite(minRadius2)) {
            boundsValid = false;
            return;
        }
        innerRadius = Math.sqrt(minRadius2);
        outerRadius = Math.sqrt(maxRadius2);
        maxSpeed = Math.sqrt(maxSpeed2);
    }

    private void rebuildBounds(Vector3d center) {
        beginBounds(center);
        for (Rock rock : dormant.values()) includeInBounds(rock);
        finishBounds();
    }

    // Adding or replacing a dormant body can enlarge the envelope. Removing one
    // (during wake-up or load reconciliation) can only make the old bounds conservative.
    void putDormant(Rock rock) {
        dormant.put(rock.id(), rock);
        boundsValid = false;
    }

    /** True unless the entire dormant population is provably outside the linear collision sweep. */
    boolean mayApproach(Vector3d position, Vector3d velocity, double safeDistance, double seconds) {
        if (dormant.isEmpty()) return false;
        if (!boundsValid || !position.isFinite() || !velocity.isFinite()
                || !(safeDistance >= 0 && Double.isFinite(safeDistance) && seconds >= 0 && Double.isFinite(seconds))) return true;
        double distance = Math.sqrt(position.distanceSquared(boundsOrigin));
        double speed = velocity.length();
        // By the reverse triangle inequality every rock is at least this far away;
        // the relative linear displacement cannot exceed (both speeds' magnitudes)*time.
        double gap = Math.max(innerRadius - distance, distance - outerRadius);
        double reach = safeDistance + seconds * (speed + maxSpeed);
        if (!Double.isFinite(gap) || !Double.isFinite(reach)) return true;
        // Widen the bound for rounding, including cancellation at very large world coordinates.
        double scale = Math.max(Math.max(outerRadius, distance), reach);
        scale = Math.max(scale, Math.max(maxAbs(position), maxAbs(boundsOrigin)));
        double margin = Math.max(1e-6, 64 * Math.ulp(scale));
        return !(gap > reach + margin);
    }

    private static double maxAbs(Vector3d vector) {
        return Math.max(Math.abs(vector.x), Math.max(Math.abs(vector.y), Math.abs(vector.z)));
    }

    static BeltData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(BeltData::new, BeltData::load, null),
                "sable_orbits_belt");
    }

    void generate(ServerLevel level, Vector3d center, Vector3d velocity, double solarMass) {
        lastTick = level.getGameTime();
        Random random = new Random(level.getSeed() ^ 408719L);
        for (int i = 0; i < MAIN_COUNT + KUIPER_COUNT; i++) {
            boolean outer = i >= MAIN_COUNT;
            Celestial type = outer ? Celestial.KUIPER : Celestial.ASTEROID;
            double au = outer ? random.nextDouble(32, 49) : random.nextDouble(2.15, 3.25);
            var elements = OrbitMath.Elements.solar(au, random.nextDouble(0.03, 0.16),
                    random.nextDouble(1, 10), i * 137.50776405 % 360,
                    random.nextDouble(360), random.nextDouble(360));
            double speed = OrbitMath.circularRelativeSpeed(elements.axis() * elements.axis(),
                    solarMass, 0, OrbitMath.PLANET_G);
            var state = elements.initial(speed);
            UUID id = new UUID(random.nextLong(), random.nextLong());
            Quaterniond rotation = new Quaterniond().rotateXYZ(random.nextDouble(Math.TAU),
                    random.nextDouble(Math.TAU), random.nextDouble(Math.TAU));
            Vector3d spin = rotation.transform(new Vector3d(0, Math.TAU / random.nextDouble(5, 36), 0));
            long pieces = Fragments.fullMask(Fragments.shape(type, id).size());
            dormant.put(id, new Rock(id, type, state.position().add(center), state.velocity().add(velocity),
                    rotation, spin, new Vector3d(), pieces));
        }
        rebuildBounds(center);
        setDirty();
    }

    // One solar kick per tracking interval, independent of Sable's substep count.
    // A drift on each side preserves the velocity phase when a body wakes up.
    void advance(long tick, Vector3d sun, double mass) {
        if (!sun.isFinite() || !(mass > 0 && Double.isFinite(mass))) {
            boundsValid = false;
            return;
        }
        if (tick == lastTick) {
            if (!boundsValid) rebuildBounds(sun);
            return;
        }
        long elapsed = tick - lastTick;
        lastTick = tick;
        // Only the loaded physics world advances. Rebase on a restored clock or a
        // missing time stamp instead of replaying days of motion in a single kick.
        if (elapsed <= 0 || elapsed > 20) {
            rebuildBounds(sun);
            setDirty();
            return;
        }
        double seconds = elapsed / 20.0;
        Vector3d delta = new Vector3d();
        beginBounds(sun);
        for (Rock rock : dormant.values()) {
            rock.position.fma(seconds * 0.5, rock.velocity);
            sun.sub(rock.position, delta);
            double factor = OrbitMath.testParticleFactor(delta.lengthSquared(), mass, OrbitMath.PLANET_G);
            rock.velocity.fma(seconds * factor, delta);
            rock.position.fma(seconds * 0.5, rock.velocity);
            rock.rotation.integrate(seconds, rock.spin.x, rock.spin.y, rock.spin.z).normalize();
            includeInBounds(rock);
        }
        finishBounds();
        setDirty();
    }

    static BeltData load(CompoundTag tag, HolderLookup.Provider registries) {
        // Bounds are derived from live positions, never trusted from persistence.
        BeltData belt = new BeltData();
        belt.lastTick = tag.getLong("tick");
        if (tag.getInt("blocks_per_au") == SystemScale.EXPANDED.au()) belt.scale = SystemScale.EXPANDED;
        for (Celestial type : BELTS) {
            ByteBuffer data = ByteBuffer.wrap(tag.getByteArray(type.id()));
            int trailing = data.remaining() % RECORD_BYTES;
            if (trailing != 0) {
                LOG.warn("Ignoring an incomplete {} record ({} trailing bytes) in sable_orbits_belt", type.id(), trailing);
            }
            while (data.remaining() >= RECORD_BYTES) {
                UUID id = new UUID(data.getLong(), data.getLong());
                Vector3d position = readVector(data);
                Vector3d velocity = readVector(data);
                Quaterniond rotation = new Quaterniond(data.getDouble(), data.getDouble(), data.getDouble(), data.getDouble());
                Vector3d spin = readVector(data), offset = readVector(data);
                long pieces = data.getLong();
                if (!position.isFinite() || !velocity.isFinite() || !spin.isFinite() || !offset.isFinite()
                        || !(rotation.lengthSquared() > 1e-12 && Double.isFinite(rotation.lengthSquared()))) {
                    LOG.warn("Skipping invalid orbit for {} in sable_orbits_belt", id);
                    continue;
                }
                if (Math.abs(rotation.lengthSquared() - 1) > 1e-12) rotation.normalize();
                belt.dormant.put(id, new Rock(id, type, position, velocity, rotation, spin, offset, pieces));
            }
        }
        return belt;
    }

    private static Vector3d readVector(ByteBuffer data) {
        return new Vector3d(data.getDouble(), data.getDouble(), data.getDouble());
    }

    private static void writeVector(ByteBuffer data, Vector3d vector) {
        data.putDouble(vector.x).putDouble(vector.y).putDouble(vector.z);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("tick", lastTick);
        tag.putInt("blocks_per_au", (int) scale.au());
        int asteroids = 0;
        int kuiper = 0;
        for (Rock rock : dormant.values()) {
            if (rock.type == Celestial.ASTEROID) asteroids++;
            else if (rock.type == Celestial.KUIPER) kuiper++;
        }
        ByteBuffer asteroidData = ByteBuffer.allocate(asteroids * RECORD_BYTES);
        ByteBuffer kuiperData = ByteBuffer.allocate(kuiper * RECORD_BYTES);
        for (Rock rock : dormant.values()) {
            ByteBuffer data;
            if (rock.type == Celestial.ASTEROID) data = asteroidData;
            else if (rock.type == Celestial.KUIPER) data = kuiperData;
            else continue;
            data.putLong(rock.id.getMostSignificantBits()).putLong(rock.id.getLeastSignificantBits());
            writeVector(data, rock.position);
            writeVector(data, rock.velocity);
            Quaterniond q = rock.rotation;
            data.putDouble(q.x).putDouble(q.y).putDouble(q.z).putDouble(q.w);
            writeVector(data, rock.spin);
            writeVector(data, rock.anchorOffset);
            data.putLong(rock.pieces);
        }
        tag.putByteArray(Celestial.ASTEROID.id(), asteroidData.array());
        tag.putByteArray(Celestial.KUIPER.id(), kuiperData.array());
        return tag;
    }
}
