package dev.sableorbits;

import dev.ryanhcode.sable.util.SableNBTUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class BeltData extends SavedData {
    record Rock(UUID id, Vector3d position, Vector3d velocity, Quaterniond rotation, Vector3d spin,
                Vector3d anchorOffset, long pieces) {
        Vector3d anchor(Vector3d dest) {
            return rotation.transform(dest.set(anchorOffset)).add(position);
        }
    }

    final Map<UUID, Rock> dormant = new LinkedHashMap<>();
    int generated;

    static BeltData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(BeltData::new, BeltData::load, null),
                "sable_orbits_belt");
    }

    private static BeltData load(CompoundTag tag, HolderLookup.Provider registries) {
        BeltData belt = new BeltData();
        belt.generated = tag.getInt("generated");
        for (Tag entry : tag.getList("rocks", Tag.TAG_COMPOUND)) {
            CompoundTag rock = (CompoundTag) entry;
            UUID id = rock.getUUID("id");
            belt.dormant.put(id, new Rock(id, SableNBTUtils.readVector3d(rock.getCompound("position")),
                    SableNBTUtils.readVector3d(rock.getCompound("velocity")),
                    SableNBTUtils.readQuaternion(rock.getCompound("rotation")),
                    SableNBTUtils.readVector3d(rock.getCompound("spin")),
                    SableNBTUtils.readVector3d(rock.getCompound("anchor")), rock.getLong("pieces")));
        }
        return belt;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("generated", generated);
        ListTag rocks = new ListTag();
        for (Rock rock : dormant.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", rock.id);
            entry.put("position", SableNBTUtils.writeVector3d(rock.position));
            entry.put("velocity", SableNBTUtils.writeVector3d(rock.velocity));
            entry.put("rotation", SableNBTUtils.writeQuaternion(rock.rotation));
            entry.put("spin", SableNBTUtils.writeVector3d(rock.spin));
            entry.put("anchor", SableNBTUtils.writeVector3d(rock.anchorOffset));
            entry.putLong("pieces", rock.pieces);
            rocks.add(entry);
        }
        tag.put("rocks", rocks);
        return tag;
    }
}
