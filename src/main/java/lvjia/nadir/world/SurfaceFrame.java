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

    public static SurfaceFrame at(BlockPos center, BlockPos pos) {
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

    /** Read-only views that preserve their plot coordinate system (meshing/exposure). */
    public interface View {
        SurfaceFrame sableOrbits$surfaceFrame(BlockPos pos);
    }

    private static final View FLAT = pos -> TOP;

    /** Created together with a buffered section view, before handing it to
     * the mesh worker. Sable addresses plots by chunk X/Z: nine immutable
     * centre positions suffice, without reading a live plot/level off-thread. */
    public static View sectionView(Level level,int minChunkX,int minChunkZ) {
        if (!PlanetaryWorld.isSurface(level)) return FLAT;
        BlockPos[] centers = null;
        for (int z=0; z<3; z++) for (int x=0; x<3; x++) {
            var center=PlanetAtlas.planetCenter(level,new BlockPos((minChunkX+x)<<4,0,(minChunkZ+z)<<4));
            if (center==null) continue;
            if (centers==null) centers=new BlockPos[9];
            centers[x+z*3]=center.immutable();
        }
        if (centers==null) return FLAT;
        var snapshot=centers;
        return pos -> {
            int x=(pos.getX()>>4)-minChunkX, z=(pos.getZ()>>4)-minChunkZ;
            var center=x>=0 && z>=0 && x<3 && z<3 ? snapshot[x+3*z] : null;
            return center==null ? TOP : at(center,pos);
        };
    }

    public static SurfaceFrame at(BlockGetter reader, BlockPos pos) {
        if (reader instanceof View view) return view.sableOrbits$surfaceFrame(pos);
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

    /** Rotate a direction in the unfolded terrain into its physical plot direction. */
    public Direction toPlot(Direction local) {
        return switch (local) {
            case UP -> up; case DOWN -> down; case EAST -> east; case WEST -> east.getOpposite();
            case SOUTH -> south; case NORTH -> south.getOpposite();
        };
    }

    public BlockPos offset(BlockPos pos, int x, int y, int z) {
        if (this == TOP) return pos.offset(x, y, z);
        return pos.offset(component(toLocal(EAST), x, y, z), component(toLocal(UP), x, y, z),
                component(toLocal(SOUTH), x, y, z));
    }

    public net.minecraft.world.phys.Vec3 rotate(double x, double y, double z) {
        return new net.minecraft.world.phys.Vec3(x*east.getStepX()+y*up.getStepX()+z*south.getStepX(),
                x*east.getStepY()+y*up.getStepY()+z*south.getStepY(), x*east.getStepZ()+y*up.getStepZ()+z*south.getStepZ());
    }

    public static boolean aquaticPlant(BlockState state) {
        return state.is(Blocks.SEAGRASS) || state.is(Blocks.TALL_SEAGRASS)
                || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT);
    }
}
