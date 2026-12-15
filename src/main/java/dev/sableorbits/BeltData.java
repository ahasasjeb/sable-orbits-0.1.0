package dev.sableorbits;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

final class BeltData extends SavedData {
    static final int MAIN_COUNT = 1_413;
    // JPL SBDB, 2026-12-15: 6,205 TNOs with semimajor axes in [30, 50] AU.
    static final int KUIPER_COUNT = 621;
    private static final int RECORD_BYTES = 2 * Long.BYTES + 16 * Double.BYTES + Long.BYTES;

    record Rock(UUID id, Celestial type, Vector3d position, Vector3d velocity, Quaterniond rotation,
                Vector3d spin, Vector3d anchorOffset, long pieces) {
        Vector3d anchor(Vector3d dest) {
            return rotation.transform(dest.set(anchorOffset)).add(position);
        }
    }

    final Map<UUID, Rock> dormant = new LinkedHashMap<>();
    private long lastTick;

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
        setDirty();
    }

    // One solar kick per tracking interval, independent of Sable's substep count.
    // A drift on each side preserves the velocity phase when a body wakes up.
    void advance(long tick, Vector3d sun, double mass) {
        double seconds = (tick - lastTick) / 20.0;
        if (seconds <= 0) return;
        lastTick = tick;
        Vector3d delta = new Vector3d();
        for (Rock rock : dormant.values()) {
            rock.position.fma(seconds * 0.5, rock.velocity);
            sun.sub(rock.position, delta);
            double factor = OrbitMath.testParticleFactor(delta.lengthSquared(), mass, OrbitMath.PLANET_G);
            rock.velocity.fma(seconds * factor, delta);
            rock.position.fma(seconds * 0.5, rock.velocity);
            rock.rotation.integrate(seconds, rock.spin.x, rock.spin.y, rock.spin.z).normalize();
        }
        setDirty();
    }

    private static BeltData load(CompoundTag tag, HolderLookup.Provider registries) {
        BeltData belt = new BeltData();
        belt.lastTick = tag.getLong("tick");
        for (Celestial type : new Celestial[]{Celestial.ASTEROID, Celestial.KUIPER}) {
            ByteBuffer data = ByteBuffer.wrap(tag.getByteArray(type.id()));
            while (data.hasRemaining()) {
                UUID id = new UUID(data.getLong(), data.getLong());
                Vector3d position = readVector(data);
                Vector3d velocity = readVector(data);
                Quaterniond rotation = new Quaterniond(data.getDouble(), data.getDouble(), data.getDouble(), data.getDouble());
                belt.dormant.put(id, new Rock(id, type, position, velocity, rotation,
                        readVector(data), readVector(data), data.getLong()));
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
        for (Celestial type : new Celestial[]{Celestial.ASTEROID, Celestial.KUIPER}) {
            int count = 0;
            for (Rock rock : dormant.values()) if (rock.type == type) count++;
            ByteBuffer data = ByteBuffer.allocate(count * RECORD_BYTES);
            for (Rock rock : dormant.values()) {
                if (rock.type != type) continue;
                data.putLong(rock.id.getMostSignificantBits()).putLong(rock.id.getLeastSignificantBits());
                writeVector(data, rock.position);
                writeVector(data, rock.velocity);
                Quaterniond q = rock.rotation;
                data.putDouble(q.x).putDouble(q.y).putDouble(q.z).putDouble(q.w);
                writeVector(data, rock.spin);
                writeVector(data, rock.anchorOffset);
                data.putLong(rock.pieces);
            }
            tag.putByteArray(type.id(), data.array());
        }
        return tag;
    }
}
