package lvjia.nadir.world;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.Tag;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelStorageSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** A contiguous 3 by 2 sheet of ordinary seeded Overworld chunks, folded once
 * into the six sides of one plot. No surface lookup ever generates a chunk. */
public final class EarthTerrain {
    public static final int RELIEF = 18;
    private static final int RADIUS = Celestial.EARTH.width() / 2;
    private static final int TILE = (2 * RADIUS + 16) & ~15;
    private static final int HALF_CHUNKS = TILE / 32;
    private static final ResourceKey<Level> SOURCE = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(Nadir.ID, "terrain_source"));
    private final int[] bottom = new int[6];
    private final ChunkAccess[][] chunks = new ChunkAccess[6 * HALF_CHUNKS][4 * HALF_CHUNKS];
    private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
    private final BlockPos anchor;
    private final ServerLevel level;
    private final Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec;

    EarthTerrain(ServerLevel level, BlockPos anchor) {
        this.level = level;
        this.anchor = anchor;
        this.biomeCodec = codec(level);
        // The normal preset supplies the noise router, surface rules, carvers,
        // multi-noise biome source and structure sets, including datapack changes.
        var server = level.getServer();
        var data = server.getWorldData();
        var settings = new DerivedLevelData(data, data.overworldData());
        var stem = WorldPresets.getNormalOverworld(level.registryAccess());
        try {
            var temp = Files.createTempDirectory("nadir-earth-");
            try (var storage = LevelStorageSource.createDefault(temp).createAccess("source")) {
                try (var source = new ServerLevel(server, Util.backgroundExecutor(), storage, settings, SOURCE, stem,
                        LoggerChunkProgressListener.createCompleted(), false, BiomeManager.obfuscateSeed(level.getSeed()),
                        List.of(), false, level.getRandomSequences())) {
                    var cache = source.getChunkSource();
                    // Request FEATURES for the one-chunk apron too. Trees, lakes
                    // and structures can write into neighbouring chunks.
                    int total = (chunks.length + 2) * (chunks[0].length + 2);
                    int completed = 0;
                    GenerationProgress.step("earth", 0, total);
                    for (int x = -1; x <= chunks.length; x++) {
                        for (int z = -1; z <= chunks[0].length; z++) {
                            var chunk = cache.getChunk(x - HALF_CHUNKS, z - HALF_CHUNKS, ChunkStatus.FEATURES, true);
                            if (x >= 0 && z >= 0 && x < chunks.length && z < chunks[0].length) chunks[x][z] = chunk;
                            GenerationProgress.step("earth", ++completed, total);
                        }
                    }
                    // Structure generation queues POI writes on the main server.
                    // Finish those writes before the temporary storage closes.
                    var flushed = new CompletableFuture<Void>();
                    server.tell(new TickTask(server.getTickCount(), () -> flushed.complete(null)));
                    server.managedBlock(flushed::isDone);
                } finally {
                    storage.deleteLevel();
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Generating Earth's Overworld chunks", exception);
        }
        chooseVerticalWindows();
    }

    // Translate a whole cutout by one constant. At high elevations this keeps
    // the original relief, tree canopies and roofs together without flattening.
    private void chooseVerticalWindows() {
        int[] heights = new int[TILE * TILE / 16];
        for (int slot = 0; slot < 6; slot++) {
            int index = 0;
            for (int i = 0; i < TILE; i += 4) for (int j = 0; j < TILE; j += 4) {
                int x = (slot % 3) * TILE + i - TILE / 2;
                int z = (slot / 3) * TILE + j - TILE / 2;
                var chunk = chunks[(x >> 4) + HALF_CHUNKS][(z >> 4) + HALF_CHUNKS];
                heights[index++] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            }
            Arrays.sort(heights);
            // Keep low ground close to the lip too. On a coast this prevents
            // a high inland ridge from sinking the entire beach into the cube.
            int low = heights[heights.length / 10] + 8;
            int high = heights[heights.length * 4 / 5];
            bottom[slot] = Math.max(0, Math.min(low, high) - RADIUS);
        }
    }

    /** Weather has a radial sea-level datum, not a storage Y. Keep horizontal climate noise
     * in the same unfolded tiles as the terrain instead of using distant Sable plot addresses. */
    public static BlockPos climatePosition(Direction up, int x, int y, int z) {
        var frame = SurfaceFrame.at(up.getStepX(), up.getStepY(), up.getStepZ());
        int u = Math.clamp(SurfaceFrame.component(frame.east, x, y, z), -RADIUS, RADIUS);
        int v = Math.clamp(SurfaceFrame.component(frame.south, x, y, z), -RADIUS, RADIUS);
        return new BlockPos(u + (frame.ordinal() % 3) * TILE,
                63 + SurfaceFrame.component(up, x, y, z) - RADIUS, v + (frame.ordinal() / 3) * TILE);
    }

    private ChunkAccess source(int x, int y, int z) {
        var frame = SurfaceFrame.at(x, y, z);
        int slot = frame.ordinal();
        int u = SurfaceFrame.component(frame.east, x, y, z);
        int v = SurfaceFrame.component(frame.south, x, y, z);
        int height = SurfaceFrame.component(frame.up, x, y, z);
        int sx = Math.clamp(u, -RADIUS, RADIUS) + (slot % 3) * TILE;
        int sz = Math.clamp(v, -RADIUS, RADIUS) + (slot / 3) * TILE;
        sample.set(sx, height + bottom[slot], sz);
        return chunks[(sx >> 4) + HALF_CHUNKS][(sz >> 4) + HALF_CHUNKS];
    }

    public record Resident(CompoundTag tag, Vec3 position) {
        public void spawn(ServerLevel level) {
            var entity = EntityType.loadEntityRecursive(tag, level, e -> {
                e.moveTo(position.x, position.y, position.z, e.getYRot(), e.getXRot());
                return e;
            });
            // Sable projects entities added in plot coordinates into the live pose.
            if (entity != null) level.addFreshEntityWithPassengers(entity);
        }
    }

    /** Only entities placed by actual structures, and only inside the retained cut. */
    List<Resident> residents() {
        List<Resident> result = new ArrayList<>();
        for (var row : chunks) for (var chunk : row) {
            if (!(chunk instanceof ProtoChunk proto)) continue;
            for (var tag : proto.getEntities()) {
                var pos = tag.getList("Pos", Tag.TAG_DOUBLE);
                if (pos.size() != 3) continue;
                double x = pos.getDouble(0), y = pos.getDouble(1), z = pos.getDouble(2);
                int column = Math.floorDiv(chunk.getPos().x + HALF_CHUNKS, HALF_CHUNKS * 2);
                int line = Math.floorDiv(chunk.getPos().z + HALF_CHUNKS, HALF_CHUNKS * 2);
                int slot = column + line * 3;
                double u = x - column * TILE - .5, v = z - line * TILE - .5;
                double h = y - bottom[slot] - .5;
                if (Math.max(Math.abs(u), Math.abs(v)) > Math.min(h, RADIUS + .5) || h > RADIUS + RELIEF) continue;
                var relative = switch (slot) {
                    case 0 -> new Vec3(u, h, v);
                    case 1 -> new Vec3(u, -h, -v);
                    case 2 -> new Vec3(h, v, u);
                    case 3 -> new Vec3(-h, v, -u);
                    case 4 -> new Vec3(-u, v, h);
                    default -> new Vec3(u, v, -h);
                };
                result.add(new Resident(tag.copy(), anchor.getCenter().add(relative)));
            }
        }
        return result;
    }

    BlockState block(int x, int y, int z, ListTag entities) {
        var chunk = source(x, y, z);
        var state = chunk.getBlockState(sample);
        if (SurfaceFrame.aquaticPlant(state) && !rooted(chunk, state, x, y, z)) return state.getFluidState().createLegacyBlock();
        if (state.hasBlockEntity()) {
            var data = chunk.getBlockEntityNbtForSaving(sample, level.registryAccess());
            if (data != null) {
                var copy = data.copy();
                copy.putInt("x", anchor.getX() + x);
                copy.putInt("y", anchor.getY() + y);
                copy.putInt("z", anchor.getZ() + z);
                if (copy.getString("id").equals("DUMMY")) copy.putBoolean("keepPacked", true);
                entities.add(copy);
            }
        }
        // Rotate log and pillar axes while retaining the generated state.
        if (state.hasProperty(BlockStateProperties.AXIS)) {
            int axis = state.getValue(BlockStateProperties.AXIS).ordinal();
            var face = SurfaceFrame.at(x, y, z).up;
            if (face.getAxis() == Direction.Axis.X) axis = (axis + 2) % 3;
            else if (face.getAxis() == Direction.Axis.Z && axis != 0) axis = 3 - axis;
            state = state.setValue(BlockStateProperties.AXIS, Direction.Axis.values()[axis]);
        }
        return state;
    }

    // FEATURES chunks have not run neighbour updates. Later features can
    // replace a seabed, and a diagonal cut can leave just the top of a plant.
    private boolean rooted(ChunkAccess chunk, BlockState state, int x, int y, int z) {
        int depth = 1;
        if (state.is(Blocks.TALL_SEAGRASS)) {
            boolean upper = state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
            var other = chunk.getBlockState(upper ? sample.below() : sample.above());
            if (!other.is(Blocks.TALL_SEAGRASS) || other.getValue(DoublePlantBlock.HALF) == state.getValue(DoublePlantBlock.HALF)) return false;
            if (upper) depth++;
        } else if (state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)) {
            while (chunk.getBlockState(sample.below(depth)).is(Blocks.KELP_PLANT)) depth++;
        }
        var frame = SurfaceFrame.at(x, y, z);
        var down = frame.down;
        if (SurfaceFrame.at(x + depth * down.getStepX(), y + depth * down.getStepY(),
                z + depth * down.getStepZ()) != frame) return false;
        var root = sample.below(depth);
        var bed = chunk.getBlockState(root);
        // A half slab or stair may support a plant in the source chunk but
        // expose an open side after folding. Check the face it will touch.
        return !bed.is(Blocks.MAGMA_BLOCK) && bed.isFaceSturdy(chunk, root, frame.up);
    }

    void biomes(CompoundTag section, int x, int y, int z) {
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        var biomes = new PalettedContainer<>(registry.asHolderIdMap(), registry.getHolderOrThrow(Biomes.PLAINS),
                PalettedContainer.Strategy.SECTION_BIOMES);
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) for (int k = 0; k < 4; k++) {
            var chunk = source(x + i * 4, y + j * 4, z + k * 4);
            var biome = chunk.getNoiseBiome(sample.getX() >> 2, sample.getY() >> 2, sample.getZ() >> 2);
            biomes.getAndSetUnchecked(i, j, k, biome);
        }
        section.put("biomes", biomeCodec.encodeStart(NbtOps.INSTANCE, biomes).getOrThrow());
    }

    private static Codec<PalettedContainerRO<Holder<Biome>>> codec(ServerLevel level) {
        var registry = level.registryAccess().registryOrThrow(Registries.BIOME);
        return PalettedContainer.codecRO(registry.asHolderIdMap(), registry.holderByNameCodec(),
                PalettedContainer.Strategy.SECTION_BIOMES, registry.getHolderOrThrow(Biomes.PLAINS));
    }

    /** Sable normally saves just a single biome per plot. Preserve the vanilla
     * 4x4x4 biome palettes for the generated sections and subsequent edits. */
    public static void transferBiomes(ServerLevelPlot plot, CompoundTag tag, boolean saving) {
        var level = plot.getSubLevel().getLevel();
        if (!PlanetaryWorld.isSurface(level) || !tag.getBoolean("nadir_earth")) return;
        var codec = codec(level);
        var chunks = tag.getCompound("chunks");
        for (var holder : plot.getLoadedChunks()) {
            var key = Long.toString(plot.toLocal(holder.getPos()).toLong());
            var sections = chunks.getCompound(key).getCompound("sections");
            for (String index : sections.getAllKeys()) {
                var data = sections.getCompound(index);
                var section = holder.getChunk().getSection(Integer.parseInt(index));
                if (saving) {
                    data.put("biomes", codec.encodeStart(NbtOps.INSTANCE, section.getBiomes()).getOrThrow());
                } else if (data.contains("biomes")) {
                    var saved = codec.parse(NbtOps.INSTANCE, data.get("biomes")).getOrThrow();
                    section.fillBiomesFromNoise((x, y, z, sampler) -> saved.get(x, y, z),
                            level.getChunkSource().randomState().sampler(), 0, 0, 0);
                }
            }
        }
    }
}
