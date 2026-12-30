package dev.sableorbits.gravity;

import dev.ryanhcode.sable.Sable;
import dev.sableorbits.SableOrbits;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.function.Supplier;

/** Transient per-level chunk index, updated by loaded generators on both logical sides. */
public final class GravityFields {
    static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, SableOrbits.ID);
    static final Supplier<AttachmentType<GravityFields>> INDEX = TYPES.register("gravity_fields",
            () -> AttachmentType.builder(GravityFields::new).build());

    private final Long2ObjectOpenHashMap<ArrayList<GravityGenerator>> columns = new Long2ObjectOpenHashMap<>();
    private GravityVolume scanner;

    GravityVolume scanner() {
        if (scanner == null) scanner = new GravityVolume();
        return scanner;
    }

    static final class Bounds {
        private int left, right, near, far;
        private boolean registered;

        void remove(GravityFields fields, GravityGenerator generator) {
            if (!registered) return;
            for (int x = left; x <= right; x++) for (int z = near; z <= far; z++) {
                long key = ChunkPos.asLong(x, z);
                var list = fields.columns.get(key);
                if (list != null && list.remove(generator) && list.isEmpty()) fields.columns.remove(key);
            }
            registered = false;
        }

        void update(GravityFields fields, GravityGenerator generator, Vec3 center, int radius) {
            int x0 = Mth.floor(center.x - radius) >> 4, x1 = Mth.floor(center.x + radius) >> 4;
            int z0 = Mth.floor(center.z - radius) >> 4, z1 = Mth.floor(center.z + radius) >> 4;
            if (registered && x0 == left && x1 == right && z0 == near && z1 == far) return;
            remove(fields, generator);
            left = x0;
            right = x1;
            near = z0;
            far = z1;
            for (int x = left; x <= right; x++) for (int z = near; z <= far; z++)
                fields.columns.computeIfAbsent(ChunkPos.asLong(x, z), key -> new ArrayList<>()).add(generator);
            registered = true;
        }
    }

    public static boolean active(Entity entity) {
        return percent(entity) > 0;
    }

    public static boolean vacuum(Entity entity) {
        return SableOrbits.isSpace(entity.level()) && !active(entity);
    }

    public static double apply(Entity entity, double vanilla) {
        if (vanilla == 0) return 0;
        int percent = percent(entity);
        if (percent > 0) return vanilla * percent / 100;
        return SableOrbits.isSpace(entity.level()) ? 0 : vanilla;
    }

    private static int percent(Entity entity) {
        var level = entity.level();
        var fields = level.getExistingDataOrNull(INDEX);
        if (fields == null || fields.columns.isEmpty()) return 0;
        Vec3 point = Sable.HELPER.projectOutOfSubLevel(level, entity.position());
        var list = fields.columns.get(ChunkPos.asLong(Mth.floor(point.x) >> 4, Mth.floor(point.z) >> 4));
        if (list == null) return 0;
        int strongest = 0;
        for (int i = 0; i < list.size(); i++) {
            var generator = list.get(i);
            if (generator.strength > strongest && generator.contains(point)) {
                strongest = generator.strength;
                if (strongest == GravityGenerator.MAX_STRENGTH) break;
            }
        }
        return strongest;
    }
}
