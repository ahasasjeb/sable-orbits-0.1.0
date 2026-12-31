package lvjia.nadir.world;

import lvjia.nadir.universe.Celestial;
import net.minecraft.world.level.block.Block;

import static net.minecraft.world.level.block.Blocks.*;

/**
 * A radial column shared by all six faces. Boundaries are fractions of the
 * reference radius, rounded to playable cells. Thin ice and ocean layers
 * occupy at least one cell. Blocks stand in for bulk composition.
 */
final class Geology {
    private final Block[] column;
    final int maxCut;

    Geology(Celestial body, Block basement) {
        int radius = body.solidRadius();
        column = new Block[radius + 1];
        int limit = body == Celestial.TITAN ? 1 : Math.min(5, radius / 3);
        for (int depth = 0; depth < radius; depth++) {
            double r = 1 - (double) depth / radius;
            Block layer = material(body, r, depth, basement);
            column[depth] = layer;
            // Even the deepest crater needs a continuous roof over an ocean.
            if (layer == WATER) limit = Math.min(limit, depth - 1);
        }
        maxCut = limit;
    }

    Block at(int depth, int x, int y, int z) {
        Block layer = column[depth];
        if (layer == WATER) {
            // Narrow ice columns keep the shell connected to the mantle in
            // Sable's solid-voxel graph when a player excavates the crust.
            int axes = (Math.abs(x) == 1 ? 1 : 0) + (Math.abs(y) == 1 ? 1 : 0) + (Math.abs(z) == 1 ? 1 : 0);
            if (axes >= 2) return BLUE_ICE;
        }
        return layer;
    }

    private static Block material(Celestial body, double r, int depth, Block basement) {
        return switch (body) {
            case MERCURY -> r < .82 ? RAW_IRON_BLOCK : basement;
            case VENUS, MARS -> r < .5 ? RAW_IRON_BLOCK : r < .9 ? BLACKSTONE : basement;
            case VESTA -> r < .42 ? RAW_IRON_BLOCK : basement;
            case CERES -> r < .75 ? TUFF : PACKED_ICE;
            case PLUTO, TRITON -> {
                if (r < .7) yield DEEPSLATE;
                if (r < .83) yield WATER;
                yield PACKED_ICE;
            }
            case HAUMEA, ERIS, MAKEMAKE, CHARON -> r < .72 ? DEEPSLATE : PACKED_ICE;
            case MOON -> {
                if (r < .15) yield RAW_IRON_BLOCK;
                if (r < .22) yield DEEPSLATE_IRON_ORE;
                yield r < .92 ? BLACKSTONE : DIORITE;
            }
            case IO -> r < .47 ? RAW_IRON_BLOCK : r < .86 ? BLACKSTONE : BASALT;
            case EUROPA -> {
                if (r < .37) yield RAW_IRON_BLOCK;
                if (r < .86) yield DEEPSLATE;
                yield depth >= 2 ? WATER : PACKED_ICE;
            }
            case GANYMEDE -> {
                if (r < .28) yield RAW_IRON_BLOCK;
                if (r < .68) yield DEEPSLATE;
                if (r < .86) yield BLUE_ICE;
                yield r < .94 ? WATER : PACKED_ICE;
            }
            // Callisto may be only partially differentiated.
            case CALLISTO -> r < .82 ? TUFF : r < .91 ? WATER : PACKED_ICE;
            case MIMAS, ENCELADUS -> depth == 1 ? WATER : TUFF;
            case TETHYS -> r < .3 ? TUFF : PACKED_ICE;
            case DIONE -> r < .57 ? TUFF : r < .76 ? WATER : PACKED_ICE;
            case RHEA, IAPETUS -> r < .49 ? TUFF : PACKED_ICE;
            // Titan's outer ice overlies a partially molten region and high-pressure ice.
            case TITAN -> r < .76 ? TUFF : r < .91 ? BLUE_ICE : PACKED_ICE;
            case MIRANDA -> r < .55 ? TUFF : PACKED_ICE;
            case ARIEL, UMBRIEL, TITANIA, OBERON -> {
                if (r < .48) yield DEEPSLATE;
                if (r < .59) yield TUFF;
                yield r < .79 ? WATER : PACKED_ICE;
            }
            // Small rubble piles and irregular moons have no assumed metal core.
            case PHOBOS, DEIMOS, DIMORPHOS, PROTEUS, NEREID -> basement;
            case JUPITER, SATURN -> r < .55 ? DEEPSLATE_IRON_ORE : BLACKSTONE;
            case URANUS, NEPTUNE -> r < .65 ? DEEPSLATE : TUFF;
            default -> basement;
        };
    }
}
