package lvjia.nadir.world;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarPlasmaBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

import java.util.List;

import static lvjia.nadir.universe.Celestial.*;

/** Build one contiguous volume. The plot owns all later edits and serialization. */
public final class PlanetTerrain {
    private PlanetTerrain() {}

    public interface Mass {
        boolean sableOrbits$earth();
        double sableOrbits$calibration();
        void sableOrbits$calibration(double value);
    }

    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(
            Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES,
            Blocks.AIR.defaultBlockState());

    /** Populate palettes once, then let Sable's normal loading path initialize
     * lighting, mass, connectivity and Rapier voxel sections in bulk. */
    public static List<EarthTerrain.Resident> build(ServerSubLevel body, Celestial type) {
        var level = body.getLevel();
        var plot = body.getPlot();
        var center = plot.getCenterBlock();
        int radius = type.solidRadius();
        long seed = RandomSupport.mixStafford13(level.getSeed() ^ type.ordinal());
        var terrain = type == EARTH ? new EarthTerrain(level, center) : null;
        var surface = terrain == null ? new Surface(type, seed) : null;
        var data = new CompoundTag();
        data.putInt("log_size", SubLevelContainer.getContainer(level).getLogPlotSize());
        data.putInt("data_version", 1);
        data.putString("biome", type == EARTH ? "minecraft:plains" : "minecraft:the_void");
        var chunks = new CompoundTag();
        if (terrain != null) data.putBoolean("nadir_earth", true);
        int extent = radius + (terrain == null ? 0 : EarthTerrain.RELIEF);
        var min = new ChunkPos(center.offset(-extent, 0, -extent));
        var max = new ChunkPos(center.offset(extent, 0, extent));
        int total = (max.x - min.x + 1) * (max.z - min.z + 1);
        int completed = 0;
        for (int cx = min.x; cx <= max.x; cx++) for (int cz = min.z; cz <= max.z; cz++) {
            GenerationProgress.step("terrain", completed++, total);
            var chunk = new ChunkPos(cx, cz);
            var sections = new CompoundTag();
            int startX = chunk.getMinBlockX() - center.getX();
            int startZ = chunk.getMinBlockZ() - center.getZ();
            var entities = new ListTag();
            int startY = -extent, endY = extent;
            for (int section = (center.getY() + startY) >> 4; section <= (center.getY() + endY) >> 4; section++) {
                int baseY = (section << 4) - center.getY();
                var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(),
                        PalettedContainer.Strategy.SECTION_STATES);
                boolean filled = false;
                for (int x = Math.max(startX, -extent); x <= Math.min(startX + 15, extent); x++) {
                    for (int z = Math.max(startZ, -extent); z <= Math.min(startZ + 15, extent); z++) {
                        for (int y = Math.max(baseY, startY); y <= Math.min(baseY + 15, endY); y++) {
                            int outside = (Math.abs(x) > radius ? 1 : 0) + (Math.abs(y) > radius ? 1 : 0)
                                    + (Math.abs(z) > radius ? 1 : 0);
                            if (outside > 1) continue;
                            BlockState state;
                            if (x == 0 && y == 0 && z == 0) state = Nadir.MASS_CORE.get().defaultBlockState();
                            else if (terrain != null) state = terrain.block(x, y, z, entities);
                            else state = surface.block(x, y, z);
                            if (state.isAir()) continue;
                            states.getAndSetUnchecked(x - startX, y - baseY, z - startZ, state);
                            filled = true;
                        }
                    }
                }
                if (filled) {
                    var tag = new CompoundTag();
                    if (terrain != null) terrain.biomes(tag, startX, baseY, startZ);
                    tag.put("block_states", STATES.encodeStart(NbtOps.INSTANCE, states).getOrThrow());
                    sections.put(Integer.toString(level.getSectionIndexFromSectionY(section)), tag);
                }
            }
            if (sections.isEmpty()) continue;
            var tag = new CompoundTag();
            tag.put("sections", sections);
            if (!entities.isEmpty()) tag.put("block_entities", entities);
            chunks.put(Long.toString(plot.toLocal(chunk).toLong()), tag);
        }
        data.put("chunks", chunks);
        GenerationProgress.step("physics", 0, 0);
        plot.load(data);
        // Store the residual in the core once. Later edits move the centre of
        // mass and change the total without re-normalizing the planet on load.
        double adjustment = type.coreMass - body.getMassTracker().getMass();
        ((Mass) plot).sableOrbits$calibration(adjustment);
        body.getSelfMassTracker().addBlockMass(level, level.getBlockState(center), center, adjustment, null);
        body.updateMergedMassData(1);
        SubLevelContainer.getContainer(level).physicsSystem().getPipeline().onStatsChanged(body);
        return terrain == null ? List.of() : terrain.residents();
    }

    /** Evaluate the outer layers only. The same 3-D noise crosses every ridge. */
    private static final class Surface {
        final Celestial body;
        final Materials palette;
        final Geology geology;
        final int radius;
        final long seed;
        final SimplexNoise noise;

        Surface(Celestial body, long seed) {
            this.body = body;
            this.seed = seed;
            radius = body.solidRadius();
            palette = materials(body);
            geology = new Geology(body, palette.deep);
            noise = new SimplexNoise(RandomSource.create(seed));
        }

        BlockState block(int x, int y, int z) {
            int shell = Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z)));
            int depth = radius - shell;
            if (body == SUN) {
                if (depth >= 4) {
                    int axes = (Math.abs(x) <= 1 ? 1 : 0) + (Math.abs(y) <= 1 ? 1 : 0) + (Math.abs(z) <= 1 ? 1 : 0);
                    if (axes < 2) return Blocks.AIR.defaultBlockState();
                }
                int heat = 0;
                if (depth == 0) {
                    double broad = noise.getValue(x * .055, y * .055, z * .055);
                    double fine = noise.getValue(x * .38, y * .38, z * .38);
                    heat = broad < -.65 ? 1 : fine + .5 * broad > 0 ? 3 : 2;
                }
                return palette.surface.defaultBlockState().setValue(SolarPlasmaBlock.HEAT, heat);
            }
            return rock(x, y, z, shell, depth).defaultBlockState();
        }

        private Block rock(int x, int y, int z, int shell, int depth) {
            if (Atmosphere.giant(body)) return geology.at(depth, x, y, z);
            if ((body == CALLISTO && shell < radius * .82) || (body == RHEA && depth > geology.maxCut)) {
                return noise.getValue(x * .37, y * .37, z * .37) > .12 ? Blocks.PACKED_ICE : Blocks.TUFF;
            }
            if (body == TITAN && depth >= 2 && depth <= 4) {
                return noise.getValue(x * .23, y * .23, z * .23) > .35 ? Blocks.WATER : Blocks.BLUE_ICE;
            }
            if (depth > geology.maxCut) return geology.at(depth, x, y, z);
            // Project onto the reference face so a cut exposes solid rock below it.
            double scale = (double) radius / shell;
            double u = x * scale, v = y * scale, w = z * scale;
            double fine = noise.getValue(u * .23, v * .23, w * .23);
            double broad = noise.getValue(u * .055, v * .055, w * .055);
            if (radius < 3) {
                if (Math.abs(x) + Math.abs(y) + Math.abs(z) == 3 * radius && fine < -.1) return Blocks.AIR;
                return fine > 0 ? palette.surface : palette.patches;
            }
            int cut;
            Block cover = broad + .4 * fine > 0 ? palette.surface : palette.patches;
            switch (body) {
                case MARS -> {
                    double canyon = Math.abs(v + 3 * broad);
                    cut = canyon < 1.5 && u > .15 * radius ? 5 : (int) (1.8 + 1.6 * broad + fine);
                    if (Math.abs(v) > .92 * radius) cover = Blocks.SNOW_BLOCK;
                }
                case VENUS, IO -> {
                    double lava = Math.abs(noise.getValue(u * .09, v * .09, w * .09));
                    cut = (int) (2.5 - 2 * broad + .6 * fine);
                    if (lava < .045) cover = body == IO ? Blocks.MAGMA_BLOCK : Blocks.BLACKSTONE;
                }
                case EUROPA, ENCELADUS, TRITON, ARIEL, MIRANDA -> {
                    boolean fracture = Math.abs(broad + fine * .2) < .085;
                    cut = fracture ? 3 : (int) (1.1 + fine);
                    if (fracture) cover = Blocks.BLUE_ICE;
                }
                case TITAN, PLUTO, MAKEMAKE -> {
                    cut = (int) (1.5 + broad + Math.sin(w * .9 + fine) * .75);
                    if (body == TITAN && broad < -.5) cover = Blocks.BLUE_TERRACOTTA;
                }
                default -> {
                    double basin = crater(u, v, w, Math.max(4, radius * .48));
                    double pitting = crater(u, v, w, 5);
                    cut = (int) (1 + .65 * fine + .85 * broad + 3.5 * basin + 1.5 * pitting);
                    if (body == MOON && broad < -.3) cover = Blocks.BASALT;
                    if (body == IAPETUS) cover = u > broad * 2 ? Blocks.BROWN_TERRACOTTA : Blocks.SNOW_BLOCK;
                    if (body == CHARON && v > radius * .86) cover = Blocks.RED_TERRACOTTA;
                    if (body == MERCURY && basin > .4) cover = Blocks.SMOOTH_BASALT;
                    if (body == CERES && basin > .25) cover = Blocks.CALCITE;
                    if (body == VESTA && v < -.8 * radius) cut += 1;
                }
            }
            cut = Math.clamp(cut, 0, geology.maxCut);
            if (depth < cut) return Blocks.AIR;
            return depth == cut ? cover : geology.at(depth, x, y, z);
        }

        private double crater(double x, double y, double z, double size) {
            double u = x / size + .5, v = y / size + .5, w = z / size + .5;
            int a = Mth.floor(u), b = Mth.floor(v), c = Mth.floor(w);
            long cell = RandomSupport.mixStafford13(seed ^ BlockPos.asLong(a, b, c));
            double dx = u - a - .38 - .24 * (cell & 255) / 255;
            double dy = v - b - .38 - .24 * (cell >> 8 & 255) / 255;
            double dz = w - c - .38 - .24 * (cell >> 16 & 255) / 255;
            double r = .22 + .16 * (cell >> 24 & 255) / 255;
            double d = (dx * dx + dy * dy + dz * dz) / (r * r);
            if (d > 1) return 0;
            return d < .7 ? 1 - d * 1.6 : -.35;
        }
    }

    private record Materials(Block surface, Block patches, Block deep) {
        Materials(Block block) {
            this(block, block, block);
        }
    }

    private static Materials materials(Celestial body) {
        return switch (body) {
            case SUN -> new Materials(Nadir.SOLAR_PLASMA.get());
            case MERCURY -> new Materials(Blocks.BASALT, Blocks.ANDESITE, Blocks.BLACKSTONE);
            case VENUS -> new Materials(Blocks.SMOOTH_BASALT, Blocks.ORANGE_TERRACOTTA, Blocks.BASALT);
            case MARS -> new Materials(Blocks.RED_SANDSTONE, Blocks.RED_TERRACOTTA, Blocks.RED_SANDSTONE);
            case CERES -> new Materials(Blocks.TUFF, Blocks.CALCITE, Blocks.DEEPSLATE);
            case VESTA -> new Materials(Blocks.DIORITE, Blocks.CALCITE, Blocks.SMOOTH_BASALT);
            case ARROKOTH -> new Materials(Blocks.RED_TERRACOTTA, Blocks.GRANITE, Blocks.BROWN_TERRACOTTA);
            case BENNU -> new Materials(Blocks.BLACKSTONE, Blocks.DEEPSLATE, Blocks.TUFF);
            case EROS, DIDYMOS, DIMORPHOS -> new Materials(Blocks.ANDESITE, Blocks.TUFF, Blocks.STONE);
            case JUPITER, SATURN -> new Materials(Blocks.BLACKSTONE);
            case URANUS, NEPTUNE -> new Materials(Blocks.TUFF);
            case PLUTO -> new Materials(Blocks.PACKED_ICE, Blocks.GRANITE, Blocks.BLUE_ICE);
            case MAKEMAKE -> new Materials(Blocks.PINK_TERRACOTTA, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE);
            case HAUMEA -> new Materials(Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.BLUE_ICE);
            case ERIS -> new Materials(Blocks.SNOW_BLOCK, Blocks.CALCITE, Blocks.PACKED_ICE);
            case MOON -> new Materials(Blocks.ANDESITE, Blocks.TUFF, Blocks.DEEPSLATE);
            case PHOBOS -> new Materials(Blocks.TUFF, Blocks.BLACKSTONE, Blocks.BASALT);
            case DEIMOS -> new Materials(Blocks.BROWN_TERRACOTTA, Blocks.TUFF, Blocks.BLACKSTONE);
            case IO -> new Materials(Blocks.YELLOW_TERRACOTTA, Blocks.MAGMA_BLOCK, Blocks.BASALT);
            case EUROPA -> new Materials(Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.BLUE_ICE);
            case GANYMEDE -> new Materials(Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.PACKED_ICE, Blocks.TUFF);
            case CALLISTO -> new Materials(Blocks.DEEPSLATE, Blocks.PACKED_ICE, Blocks.BASALT);
            case MIMAS -> new Materials(Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.BLUE_ICE);
            case ENCELADUS -> new Materials(Blocks.SNOW_BLOCK, Blocks.BLUE_ICE, Blocks.PACKED_ICE);
            case TETHYS -> new Materials(Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.BLUE_ICE);
            case DIONE -> new Materials(Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.PACKED_ICE, Blocks.TUFF);
            case RHEA -> new Materials(Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.BLUE_ICE);
            case TITAN -> new Materials(Blocks.ORANGE_TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.PACKED_ICE);
            case IAPETUS -> new Materials(Blocks.SNOW_BLOCK, Blocks.BROWN_TERRACOTTA, Blocks.PACKED_ICE);
            case MIRANDA -> new Materials(Blocks.PACKED_ICE, Blocks.ANDESITE, Blocks.BLUE_ICE);
            case ARIEL -> new Materials(Blocks.CALCITE, Blocks.PACKED_ICE, Blocks.TUFF);
            case UMBRIEL -> new Materials(Blocks.BLACKSTONE, Blocks.DEEPSLATE, Blocks.PACKED_ICE);
            case TITANIA -> new Materials(Blocks.PACKED_ICE, Blocks.ANDESITE, Blocks.TUFF);
            case OBERON -> new Materials(Blocks.GRANITE, Blocks.PACKED_ICE, Blocks.DEEPSLATE);
            case PROTEUS -> new Materials(Blocks.BASALT, Blocks.BLACKSTONE, Blocks.TUFF);
            case TRITON -> new Materials(Blocks.SNOW_BLOCK, Blocks.PINK_TERRACOTTA, Blocks.BLUE_ICE);
            case NEREID -> new Materials(Blocks.GRAY_TERRACOTTA, Blocks.PACKED_ICE, Blocks.ANDESITE);
            case CHARON -> new Materials(Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.PACKED_ICE, Blocks.BLUE_ICE);
            default -> throw new IllegalArgumentException("Missing terrain for " + body);
        };
    }

}
