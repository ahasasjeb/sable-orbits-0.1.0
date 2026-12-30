package dev.sableorbits.thruster;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Stored once in the overworld, including reservations in unloaded chunks and other dimensions. */
final class EngineNames extends SavedData {
    private static final Pattern ALIAS = Pattern.compile("[a-z][a-z0-9_-]{0,23}");
    private static final Factory<EngineNames> FACTORY = new Factory<>(EngineNames::new, EngineNames::load, null);
    private final Map<String, String> owners = new HashMap<>();
    private int next = 1;

    static EngineNames get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "sable_orbits_engines");
    }

    private static EngineNames load(CompoundTag tag, HolderLookup.Provider provider) {
        var names = new EngineNames();
        names.next = Math.max(1, tag.getInt("next"));
        var entries = tag.getCompound("owners");
        for (String name : entries.getAllKeys()) names.owners.put(name, entries.getString(name));
        return names;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putInt("next", next);
        var entries = new CompoundTag();
        owners.forEach(entries::putString);
        tag.put("owners", entries);
        return tag;
    }

    static String id(int serial) {
        return "#" + Integer.toString(serial, 36);
    }

    private String location(ThrusterEntity engine) {
        return engine.getLevel().dimension().location() + "/" + engine.getBlockPos().asLong();
    }

    void claim(ThrusterEntity engine) {
        String here = location(engine);
        if (engine.serial <= 0 || !here.equals(owners.getOrDefault(id(engine.serial), here))) {
            while (owners.containsKey(id(next))) next++;
            engine.serial = next++;
            engine.alias = "";
            engine.setChanged();
        }
        if (owners.putIfAbsent(id(engine.serial), here) == null) setDirty();
        if (!engine.alias.isEmpty() && !rename(engine, engine.alias)) {
            engine.alias = "";
            engine.setChanged();
        }
    }

    boolean rename(ThrusterEntity engine, String alias) {
        String here = location(engine);
        if (alias.equals(engine.alias) && (alias.isEmpty() || here.equals(owners.get(alias)))) return true;
        if (!alias.isEmpty() && (!ALIAS.matcher(alias).matches()
                || !here.equals(owners.getOrDefault(alias, here)))) return false;
        owners.remove(engine.alias, here);
        if (!alias.isEmpty()) owners.put(alias, here);
        engine.alias = alias;
        engine.setChanged();
        setDirty();
        return true;
    }

    void release(ThrusterEntity engine) {
        String here = location(engine);
        owners.remove(id(engine.serial), here);
        owners.remove(engine.alias, here);
        setDirty();
    }
}
