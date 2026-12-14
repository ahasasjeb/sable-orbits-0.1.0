package dev.sableorbits;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Connected, mineable clusters. Offsets also describe the distant, untracked shapes. */
final class Fragments {
    record Piece(BlockPos offset, Block block) {}

    private static final Block[] ROCK = {Blocks.STONE, Blocks.ANDESITE, Blocks.TUFF,
            Blocks.COBBLESTONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE};
    private static final Block[] FROST = {Blocks.PACKED_ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.ICE};
    private static final int LEGACY_VARIANTS = 16;
    static final int VARIANTS = 256;
    private static final Block[][] PALETTES = {
            {Blocks.BASALT, Blocks.BLACKSTONE, Blocks.DEEPSLATE, Blocks.TUFF},
            {Blocks.STONE, Blocks.ANDESITE, Blocks.COBBLESTONE, Blocks.DIORITE},
            {Blocks.GRANITE, Blocks.TERRACOTTA, Blocks.BROWN_TERRACOTTA, Blocks.RED_TERRACOTTA},
            {Blocks.CALCITE, Blocks.DIORITE, Blocks.TUFF, Blocks.SMOOTH_BASALT}
    };
    private static final List<List<Piece>> RINGS = new ArrayList<>();
    private static final List<List<Piece>> ROCKS = new ArrayList<>();
    private static final List<List<Piece>> OUTER = new ArrayList<>();
    private static final List<List<Piece>> BELT = new ArrayList<>();

    // Horizontal slices from top to bottom. Each occupied voxel has one bit in
    // the distant renderer's mask, in this same order on both ends of the wire.
    private static final Map<Celestial, List<Piece>> FIXED = Map.of(
            Celestial.DIDYMOS, model("""
                    .....
                    ..t..
                    .asa.
                    ..s..
                    .....

                    ..a..
                    .tss.
                    assta
                    .sat.
                    ..s..

                    .tss.
                    asass
                    sstsa
                    tsass
                    .aat.

                    ..s..
                    .sta.
                    tssas
                    .ass.
                    ..t..

                    .....
                    .....
                    .tsa.
                    .....
                    .....
                    """),
            Celestial.DIMORPHOS, model("""
                    ta
                    .d

                    st
                    at
                    """),
            Celestial.ARROKOTH, model("""
                    .........
                    .rgo..rr.
                    .ror..grr
                    .rg...or.
                    .........

                    .rro.....
                    rgorr.gro
                    orrrgwrro
                    rrorg.rgr
                    .grr.....

                    .........
                    .orr..rg.
                    .rrg..ror
                    .grr..rr.
                    .........
                    """),
            Celestial.BENNU, model("""
                    .....
                    .....
                    ..b..
                    .....
                    .....

                    .....
                    .dbd.
                    .bbd.
                    .bdd.
                    .....

                    .bdb.
                    dbbdb
                    bdbbd
                    dbbdb
                    .ddb.

                    .....
                    .dbb.
                    .bdd.
                    .bdb.
                    .....

                    .....
                    .....
                    ..d..
                    .....
                    .....
                    """),
            Celestial.EROS, model("""
                    .........
                    ..at.....
                    .ts...sa.
                    ......ts.
                    .........

                    .aa......
                    tssa.....
                    asststssa
                    .saattass
                    ......ta.

                    .........
                    .st......
                    .ast..as.
                    ......ta.
                    .........
                    """),
            Celestial.VESTA, model("""
                    ..a..
                    .sqs.
                    .qsa.
                    .ss..
                    .....

                    .ssa.
                    aqssa
                    sssqs
                    qsass
                    .sqs.

                    .ass.
                    ssasq
                    asssa
                    ssaqs
                    .qas.

                    .....
                    .asq.
                    .s.a.
                    .as..
                    .....
                    """));

    private static final Map<String, Celestial> FIXED_TICKETS = new HashMap<>();
    private static final Set<Block> MATERIALS = new HashSet<>(List.of(ROCK));

    static {
        FIXED.forEach((type, pieces) -> {
            FIXED_TICKETS.put(SolarSystem.TICKET_PREFIX + type.id(), type);
            for (Piece piece : pieces) MATERIALS.add(piece.block);
        });
        for (int i = 0; i < VARIANTS; i++) {
            RINGS.add(ice(i));
            ROCKS.add(rock(i, false));
            OUTER.add(rock(i, true));
            BELT.add(belt(i));
        }
    }

    static List<Piece> shape(Celestial type, UUID id, boolean expanded) {
        if (type.namedAsteroid()) return FIXED.get(type);
        int variant = Math.floorMod(id.hashCode(), expanded ? VARIANTS : LEGACY_VARIANTS);
        return switch (type) {
            case ICE -> RINGS.get(variant);
            case ASTEROID -> expanded ? BELT.get(variant) : ROCKS.get(variant);
            case TROJAN -> ROCKS.get(variant).subList(0, 5);
            case KUIPER -> OUTER.get(variant);
            default -> throw new IllegalArgumentException(type.id());
        };
    }

    static long fullMask(int count) {
        return -1L >>> (Long.SIZE - count);
    }

    private static List<Piece> belt(int variant) {
        Random random = new Random(1061L * variant + 83567);
        Block[] palette = PALETTES[variant % PALETTES.length];
        int count = 5 + random.nextInt(60);
        int xLimit = 2 + random.nextInt(4);
        int yLimit = 1 + random.nextInt(3);
        int zLimit = 2 + random.nextInt(4);
        Block base = palette[random.nextInt(palette.length)];
        List<Piece> pieces = new ArrayList<>(count);
        Set<BlockPos> occupied = new HashSet<>();
        pieces.add(new Piece(BlockPos.ZERO, base));
        occupied.add(BlockPos.ZERO);
        while (pieces.size() < count) {
            BlockPos offset = pieces.get(random.nextInt(pieces.size())).offset
                    .relative(Direction.from3DDataValue(random.nextInt(6)));
            if (Math.abs(offset.getX()) > xLimit || Math.abs(offset.getY()) > yLimit
                    || Math.abs(offset.getZ()) > zLimit || !occupied.add(offset)) continue;
            Block block = random.nextInt(5) < 3 ? base : palette[random.nextInt(palette.length)];
            if (random.nextInt(45) == 0) block = Blocks.RAW_IRON_BLOCK;
            pieces.add(new Piece(offset, block));
        }
        return List.copyOf(pieces);
    }

    private static List<Piece> model(String slices) {
        List<Piece> pieces = new ArrayList<>();
        String[] layers = slices.strip().split("\n\n");
        for (int y = 0; y < layers.length; y++) {
            String[] rows = layers[y].split("\n");
            for (int z = 0; z < rows.length; z++) {
                String row = rows[z];
                for (int x = 0; x < row.length(); x++) {
                    char material = row.charAt(x);
                    if (material == '.') continue;
                    Block block = switch (material) {
                        case 's' -> Blocks.STONE;
                        case 'a' -> Blocks.ANDESITE;
                        case 't' -> Blocks.TUFF;
                        case 'd' -> Blocks.DEEPSLATE;
                        case 'b' -> Blocks.BLACKSTONE;
                        case 'q' -> Blocks.DIORITE;
                        case 'r' -> Blocks.RED_TERRACOTTA;
                        case 'o' -> Blocks.ORANGE_TERRACOTTA;
                        case 'g' -> Blocks.GRANITE;
                        case 'w' -> Blocks.WHITE_TERRACOTTA;
                        default -> throw new IllegalArgumentException("Unknown asteroid material " + material);
                    };
                    var offset = new BlockPos(x - row.length() / 2, layers.length / 2 - y, z - rows.length / 2);
                    pieces.add(new Piece(offset, block));
                }
            }
        }
        if (pieces.size() > Long.SIZE) throw new IllegalArgumentException("Asteroid exceeds snapshot mask");
        return List.copyOf(pieces);
    }

    static double naturalMass(String ticket, BlockPos offset, Block block) {
        Celestial type = FIXED_TICKETS.get(ticket);
        if (type == null) return 0;
        for (Piece piece : FIXED.get(type)) {
            if (piece.block == block && piece.offset.equals(offset)) {
                return switch (type) {
                    case DIDYMOS -> 0.1;
                    case DIMORPHOS -> 0.01;
                    default -> 0.02;
                };
            }
        }
        return 0;
    }

    static boolean isMaterial(Block block) {
        return MATERIALS.contains(block);
    }

    static boolean isRock(Block block) {
        for (Block rock : ROCK) if (rock == block) return true;
        return false;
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
