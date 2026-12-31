package lvjia.nadir.world;

import com.google.common.collect.ImmutableList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

import static net.minecraft.core.Direction.*;

/** The same right-handed axes as the six cutouts in EarthTerrain. */
public enum SurfaceFrame {
    TOP(EAST, UP, SOUTH),
    BOTTOM(EAST, DOWN, NORTH),
    RIGHT(SOUTH, EAST, UP),
    LEFT(NORTH, WEST, UP),
    FRONT(WEST, SOUTH, UP),
    BACK(EAST, NORTH, UP);

    public final Direction east, up, south, down;
    public final List<Direction> sides;
    public final ImmutableList<Direction> flowDirections;

    SurfaceFrame(Direction east, Direction up, Direction south) {
        this.east = east;
        this.up = up;
        this.south = south;
        down = up.getOpposite();
        sides = List.of(south.getOpposite(), east, south, east.getOpposite());
        flowDirections = ImmutableList.of(down, south, south.getOpposite(), east, east.getOpposite());
    }

    public static SurfaceFrame at(int x, int y, int z) {
        int a = Math.abs(x), b = Math.abs(y), c = Math.abs(z);
        if (b >= a && b >= c) return y > 0 ? TOP : BOTTOM;
        if (a >= c) return x > 0 ? RIGHT : LEFT;
        return z > 0 ? FRONT : BACK;
    }

    static SurfaceFrame at(BlockPos center, BlockPos pos) {
        return at(pos.getX() - center.getX(), pos.getY() - center.getY(), pos.getZ() - center.getZ());
    }

    public static List<Direction> inflow(Level level, BlockPos pos) {
        var center = PlanetAtlas.planetCenter(level, pos);
        if (center == null) return TOP.sides;
        int x = pos.getX() - center.getX();
        int y = pos.getY() - center.getY();
        int z = pos.getZ() - center.getZ();
        var frame = at(x, y, z);
        int radius = component(frame.up, x, y, z);
        boolean ridge = Math.abs(component(frame.east, x, y, z)) == radius
                || Math.abs(component(frame.south, x, y, z)) == radius;
        return ridge ? frame.flowDirections : frame.sides;
    }

    public static SurfaceFrame at(BlockGetter reader, BlockPos pos) {
        if (reader instanceof Level level) {
            var frame = PlanetAtlas.frame(level, pos);
            if (frame != null) return frame;
        }
        return TOP;
    }

    public static int component(Direction axis, int x, int y, int z) {
        return axis.getAxis().choose(x, y, z) * axis.getAxisDirection().getStep();
    }

    public static short slopeKey(BlockGetter reader, BlockPos origin, BlockPos pos) {
        int x = pos.getX() - origin.getX();
        int y = pos.getY() - origin.getY();
        int z = pos.getZ() - origin.getZ();
        if (reader instanceof Level level && PlanetaryWorld.isSurface(level)) {
            return (short) ((x & 31) << 10 | (y & 31) << 5 | z & 31);
        }
        return (short) ((x + 128 & 255) << 8 | z + 128 & 255);
    }

    public Direction toLocal(Direction direction) {
        if (direction == up) return UP;
        if (direction == down) return DOWN;
        if (direction == east) return EAST;
        if (direction == south) return SOUTH;
        return direction == east.getOpposite() ? WEST : NORTH;
    }

    public static boolean aquaticPlant(BlockState state) {
        return state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)
                || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT);
    }
}
