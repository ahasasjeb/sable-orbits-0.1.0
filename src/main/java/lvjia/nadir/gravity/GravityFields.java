package lvjia.nadir.gravity;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.Sable;
import lvjia.nadir.Nadir;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.PlanetAtlas;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Transient per-level chunk index, updated by loaded generators on both logical sides. */
public final class GravityFields {
    static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, Nadir.ID);
    static final Supplier<AttachmentType<GravityFields>> INDEX = TYPES.register("gravity_fields",
            () -> AttachmentType.builder(GravityFields::new).build());
    // Player abilities are saved on logout. Persist ownership alongside them, not per level.
    private static final Supplier<AttachmentType<Boolean>> AUTO_FLIGHT = TYPES.register("vacuum_flight",
            () -> AttachmentType.builder(() -> false).serialize(Codec.BOOL).build());

    private final Long2ObjectOpenHashMap<ArrayList<GravityGenerator>> columns = new Long2ObjectOpenHashMap<>();
    private GravityVolume scanner;
    private List<SystemSnapshot.Entry> planets = List.of();

    public static void setOrbit(Level level, SystemSnapshot snapshot) {
        level.getData(INDEX).planets = snapshot.entries().stream().filter(entry -> entry.mass() > 0).toList();
    }

    public static List<SystemSnapshot.Entry> planets(Level level) {
        var fields = level.getExistingDataOrNull(INDEX);
        return fields == null ? List.of() : fields.planets;
    }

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
        return PlanetaryWorld.inOrbit(entity) && !active(entity) && PlanetAtlas.near(entity) == null;
    }

    public static void tickPlayer(Player player) {
        boolean vacuum = vacuum(player);
        if (player instanceof ServerPlayer server) {
            var abilities = server.getAbilities();
            boolean automatic = vacuum && server.isCreative() && server.mayFly();
            if (automatic && !abilities.flying) {
                server.setData(AUTO_FLIGHT, true);
                abilities.flying = true;
                server.onUpdateAbilities();
            } else if (!automatic && server.hasData(AUTO_FLIGHT)) {
                server.removeData(AUTO_FLIGHT);
                // Return only the flight we switched on, once. Never change mayfly,
                // spectator flight or an existing flight supplied by the player/another mod.
                if (server.isCreative() && abilities.flying) {
                    abilities.flying = false;
                    server.onUpdateAbilities();
                }
            }
        }
        if (vacuum) {
            player.resetFallDistance();
            if (player.isFallFlying()) player.stopFallFlying();
        }
    }

    public static double apply(Entity entity, double vanilla) {
        if (vanilla == 0) return 0;
        int percent = percent(entity);
        if (percent > 0) return vanilla * percent / 100;
        return PlanetaryWorld.inOrbit(entity) ? 0 : vanilla;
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
