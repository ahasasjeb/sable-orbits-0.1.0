package dev.sableorbits;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Connected, mineable clusters. Offsets also describe the distant, untracked shapes. */
final class Fragments {
    record Piece(BlockPos offset, Block block) {}

    private static final Block[] ROCK = {Blocks.STONE, Blocks.ANDESITE, Blocks.TUFF,
            Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE};
    private static final Block[] FROST = {Blocks.PACKED_ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.ICE};
    private static final int VARIANTS = 16;
    private static final List<List<Piece>> RINGS = new ArrayList<>();
    private static final List<List<Piece>> ROCKS = new ArrayList<>();
    private static final List<List<Piece>> OUTER = new ArrayList<>();

    static {
        for (int i = 0; i < VARIANTS; i++) {
            RINGS.add(ice(i));
            ROCKS.add(rock(i, false));
            OUTER.add(rock(i, true));
        }
    }

    static List<Piece> shape(Celestial type, UUID id) {
        int variant = Math.floorMod(id.hashCode(), VARIANTS);
        return switch (type) {
            case ICE -> RINGS.get(variant);
            case ASTEROID -> ROCKS.get(variant);
            case KUIPER -> OUTER.get(variant);
            default -> throw new IllegalArgumentException(type.id());
        };
    }

    private static List<Piece> ice(int variant) {
        Random random = new Random(5189L + variant);
        List<Piece> blocks = new ArrayList<>();
        // A continuous spine with broken edges, curved slightly towards Saturn.
        for (int z = -5; z <= 5; z++) {
            int x = Math.abs(z) == 5 ? -1 : 0;
            blocks.add(new Piece(new BlockPos(x, 0, z), Blocks.PACKED_ICE));
            if (x == -1 || random.nextBoolean()) {
                blocks.add(new Piece(new BlockPos(x + 1, 0, z), FROST[random.nextInt(FROST.length)]));
            }
            if (random.nextInt(4) != 0) {
                blocks.add(new Piece(new BlockPos(x - 1, 0, z), FROST[random.nextInt(FROST.length)]));
            }
            if (random.nextInt(7) == 0) {
                blocks.add(new Piece(new BlockPos(x, random.nextBoolean() ? 1 : -1, z), Blocks.BLUE_ICE));
            }
        }
        return blocks;
    }

    private static List<Piece> rock(int variant, boolean icy) {
        Random random = new Random(137L + 103 * variant);
        List<Piece> blocks = new ArrayList<>();
        Block base = ROCK[variant % ROCK.length];
        int count = 5 + random.nextInt(18);
        blocks.add(new Piece(BlockPos.ZERO, base));
        while (blocks.size() < count) {
            BlockPos at = blocks.get(random.nextInt(blocks.size())).offset.relative(
                    Direction.from3DDataValue(random.nextInt(6)));
            if (blocks.stream().anyMatch(piece -> piece.offset.equals(at))) continue;
            Block block = random.nextBoolean() ? base : ROCK[random.nextInt(ROCK.length)];
            if (icy && random.nextBoolean()) block = FROST[random.nextInt(FROST.length)];
            blocks.add(new Piece(at, block));
        }
        return blocks;
    }

    private Fragments() {}
}
