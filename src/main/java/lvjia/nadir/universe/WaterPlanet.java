package lvjia.nadir.universe;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;

public final class WaterPlanet {
    private static final String SIDE = "sable_orbits:water_side";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    public static int side(ServerSubLevel body) {
        return body.getUserDataTag().getInt(SIDE);
    }

    static void build(ServerSubLevel body, SystemScale scale) {
        var level = body.getLevel();
        var templates = level.getStructureManager();
        var wrecks = templates.listTemplates()
                .filter(id -> id.getNamespace().equals("minecraft") && id.getPath().startsWith("shipwreck/"))
                .sorted().toList();
        RandomSource random = RandomSource.create(level.getSeed() ^ 0x53484950L);
        var wreck = templates.get(wrecks.get(random.nextInt(wrecks.size()))).orElseThrow();
        Rotation rotation = Rotation.getRandom(random);
        var size = wreck.getSize(rotation);
        int longest = Math.max(size.getX(), Math.max(size.getY(), size.getZ()));
        // Enlarge the planet, not the actual shipwreck, its loot or block-sized furnishings.
        int side = scale.roundedSide(longest);
        CompoundTag data = new CompoundTag();
        data.putInt(SIDE, side);
        body.setUserDataTag(data);

        var plot = body.getPlot();
        int half = side / 2;
        BlockPos low = plot.getCenterBlock().offset(-half, -half, -half);
        BlockPos high = low.offset(side - 1, side - 1, side - 1);
        ChunkPos.rangeClosed(new ChunkPos(low), new ChunkPos(high)).forEach(plot::newEmptyChunk);
        for (BlockPos pos : BlockPos.betweenClosed(low, high)) {
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), FLAGS);
        }

        int margin = Math.max(1, side / 10);
        int x = random.nextIntBetweenInclusive(margin, side - size.getX() - margin);
        int z = random.nextIntBetweenInclusive(margin, side - size.getZ() - margin);
        int depth = Math.max(2, side / 10);
        BlockPos origin = wreck.getZeroPositionWithTransform(low.offset(x, depth, z), Mirror.NONE, rotation);
        var settings = new StructurePlaceSettings().setRandom(random).setRotation(rotation)
                .setKnownShape(true).setFinalizeEntities(true)
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_AND_AIR);
        wreck.placeInWorld(level, origin, origin, settings, random, FLAGS);
        buildSeabed(level, low, side, depth, random);
        for (var marker : wreck.filterBlocks(origin, settings, Blocks.STRUCTURE_BLOCK)) {
            if (marker.nbt() == null) continue;
            var table = switch (marker.nbt().getString("metadata")) {
                case "map_chest" -> BuiltInLootTables.SHIPWRECK_MAP;
                case "supply_chest" -> BuiltInLootTables.SHIPWRECK_SUPPLY;
                case "treasure_chest" -> BuiltInLootTables.SHIPWRECK_TREASURE;
                default -> null;
            };
            if (table != null) RandomizableContainer.setBlockEntityLootTable(level, random, marker.pos().below(), table);
        }
    }

    private static void buildSeabed(ServerLevel level, BlockPos low, int side, int depth, RandomSource random) {
        SimplexNoise dunes = new SimplexNoise(random);
        SimplexNoise patches = new SimplexNoise(random);
        int limit = Math.max(2, side / 6);
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                BlockPos column = low.offset(x, 0, z);
                double slope = dunes.getValue(x * 0.08, z * 0.08);
                double patch = patches.getValue(x * 0.16, z * 0.16);
                int height = Math.clamp(Math.round(depth + (limit - depth) * slope + 0.5 * patch), 2, limit);
                // Support the actual hull, including broken and capsized variants.
                // The cap keeps even the tallest bank below the upper five sixths of the cube.
                for (int y = depth; y <= limit; y++) {
                    if (!level.getBlockState(column.above(y)).is(Blocks.WATER)) {
                        height = y;
                        break;
                    }
                }
                level.setBlock(column, Blocks.SANDSTONE.defaultBlockState(), FLAGS);
                for (int y = 1; y < height - 1; y++) {
                    level.setBlock(column.above(y), Blocks.SAND.defaultBlockState(), FLAGS);
                }
                Block top = Blocks.SAND;
                if (patch < -0.55) top = Blocks.GRAVEL;
                if (patch > 0.65) top = Blocks.CLAY;
                level.setBlock(column.above(height - 1), top.defaultBlockState(), FLAGS);
                BlockPos plant = column.above(height);
                if (patch > 0 && random.nextFloat() < 0.35f && level.getBlockState(plant).is(Blocks.WATER)) {
                    level.setBlock(plant, Blocks.SEAGRASS.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    private WaterPlanet() {}
}
