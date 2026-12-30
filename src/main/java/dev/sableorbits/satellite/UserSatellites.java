package dev.sableorbits.satellite;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Player spacecraft start disarmed. Only their local computer may arm them. */
public final class UserSatellites extends SavedData {
    private final Map<UUID, Satellite> registry = new LinkedHashMap<>();
    public final Map<UUID, Satellite> craft = Collections.unmodifiableMap(registry);

    boolean remove(UUID id) {
        var removed = registry.remove(id);
        if (removed == null) return false;
        removed.discardCamera();
        return true;
    }

    public static UserSatellites get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(UserSatellites::new, UserSatellites::load, null),
                "sable_orbits_spacecraft");
    }

    Satellite add(UUID id, double charge) {
        Satellite computer = new Satellite();
        computer.craft = id;
        computer.owner = this;
        computer.disarm();
        computer.power.restore(charge);
        registry.put(id, computer);
        setDirty();
        return computer;
    }

    private static UserSatellites load(CompoundTag tag, HolderLookup.Provider provider) {
        var data = new UserSatellites();
        for (Tag item : tag.getList("craft", Tag.TAG_COMPOUND)) {
            var record = (CompoundTag) item;
            if (!record.hasUUID("craft")) continue;
            var flight = Satellite.load(record, provider);
            flight.owner = data;
            flight.disarm();
            data.registry.put(flight.craft, flight);
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var records = new ListTag();
        for (var flight : craft.values()) records.add(flight.save(new CompoundTag(), provider));
        tag.put("craft", records);
        return tag;
    }
}
