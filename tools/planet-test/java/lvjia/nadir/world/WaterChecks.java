package lvjia.nadir.world;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;

import java.util.EnumSet;

final class WaterChecks {
    private static void check(boolean condition, String error) {
        if (!condition) throw new IllegalStateException(error);
    }

    static void generated(ServerSubLevel earth) {
        var level = earth.getLevel();
        var center = earth.getPlot().getCenterBlock();
        var faces = EnumSet.noneOf(Direction.class);
        int plants = 0;
        for (var holder : earth.getPlot().getLoadedChunks()) {
            var chunk = holder.getChunk();
            for (int index = 0; index < chunk.getSections().length; index++) {
                var section = chunk.getSection(index);
                if (!section.maybeHas(SurfaceFrame::aquaticPlant)) continue;
                var start = chunk.getPos().getBlockAt(0, chunk.getSectionYFromSectionIndex(index) << 4, 0);
                for (var pos : BlockPos.betweenClosed(start, start.offset(15, 15, 15))) {
                    var state = chunk.getBlockState(pos);
                    if (!SurfaceFrame.aquaticPlant(state)) continue;
                    var frame = PlanetAtlas.frame(level, pos);
                    faces.add(frame.up);
                    plants++;
                    if (!state.canSurvive(level, pos)) throw new IllegalStateException("Unsupported " + state + " at "
                            + pos.subtract(center) + " face=" + frame + " support=" + level.getBlockState(pos.relative(frame.down)));
                    var next = level.getBlockState(pos.relative(frame.up));
                    if (state.is(Blocks.TALL_SEAGRASS) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER) {
                        check(next.is(Blocks.TALL_SEAGRASS) && next.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER,
                                "Broken tall seagrass " + pos);
                    }
                    if (state.is(Blocks.KELP_PLANT)) check(next.is(Blocks.KELP_PLANT) || next.is(Blocks.KELP), "Broken kelp " + pos);
                }
            }
        }
        check(faces.size() == 6, "Missing aquatic plants on " + faces);
        System.out.println("PLANETS_PLANTS count=" + plants + " faces=" + faces);
    }

    private static BlockPos floor(ServerSubLevel earth, SurfaceFrame frame) {
        return earth.getPlot().getCenterBlock().relative(frame.up, Celestial.EARTH.width() / 2 + 1);
    }

    private static BlockPos ridge(ServerSubLevel earth, int z) {
        int outer = Celestial.EARTH.width() / 2 + 2;
        return earth.getPlot().getCenterBlock().offset(outer, outer, z);
    }

    static void start(ServerSubLevel earth) {
        var level = earth.getLevel();
        // Two enclosed channels over the same right angle, one in each direction.
        for (int z : new int[]{-15, 15}) {
            var corner = ridge(earth, z);
            for (int x = -4; x <= 1; x++) for (int y = -4; y <= 1; y++) for (int dz = -1; dz <= 1; dz++) {
                boolean channel = dz == 0 && Math.max(x, y) == 0 && Math.min(x, y) >= -3;
                level.setBlock(corner.offset(x, y, dz), (channel ? Blocks.AIR : Blocks.STONE).defaultBlockState(), 2 | 16);
            }
            level.setBlockAndUpdate(z < 0 ? corner.below(3) : corner.west(3), Blocks.WATER.defaultBlockState());
        }
        for (var frame : SurfaceFrame.values()) {
            var floor = floor(earth, frame);
            check(PlanetAtlas.frame(level, floor) == frame, "Test basin outside plot " + frame);
            var lava = floor.relative(frame.south, 6);
            for (var side : frame.sides) {
                for (int y = 1; y <= 3; y++) {
                    level.setBlock(lava.relative(side).relative(frame.up, y), Blocks.STONE.defaultBlockState(), 2 | 16);
                }
            }
            level.setBlockAndUpdate(lava, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(lava.relative(frame.up), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(lava.relative(frame.up, 3), Blocks.LAVA.defaultBlockState());
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = 0; y <= 4; y++) {
                var pos = floor.relative(frame.east, x).relative(frame.south, z).relative(frame.up, y);
                boolean wall = y == 0 || Math.abs(x) == 3 || Math.abs(z) == 3;
                level.setBlock(pos, (wall ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2 | 16);
            }
            level.setBlockAndUpdate(floor.relative(frame.up, 3), Blocks.WATER.defaultBlockState());
            var grass = floor.relative(frame.east, 2).relative(frame.up);
            level.setBlockAndUpdate(grass, Blocks.SEAGRASS.defaultBlockState());
            level.setBlockAndUpdate(grass.relative(frame.up), Blocks.WATER.defaultBlockState());
            ((BonemealableBlock) Blocks.SEAGRASS).performBonemeal(level, level.random, grass, level.getBlockState(grass));
            var kelp = floor.relative(frame.east, -2).relative(frame.up);
            level.setBlockAndUpdate(kelp, Blocks.KELP.defaultBlockState());
            level.setBlockAndUpdate(kelp.relative(frame.up), Blocks.WATER.defaultBlockState());
            check(level.getBlockState(kelp).is(Blocks.KELP), "Kelp placement " + frame + " " + level.getBlockState(kelp));
            ((BonemealableBlock) Blocks.KELP).performBonemeal(level, level.random, kelp, level.getBlockState(kelp));
        }
    }

    static void verify(ServerSubLevel earth) {
        var level = earth.getLevel();
        for (var frame : SurfaceFrame.values()) {
            var base = floor(earth, frame).relative(frame.up);
            var lava = base.relative(frame.south, 6);
            check(level.getBlockState(lava).is(Blocks.STONE)
                    && level.getFluidState(lava.relative(frame.up)).is(Fluids.FLOWING_LAVA), "Lava fall " + frame);
            var fall = level.getFluidState(base.relative(frame.up));
            check(fall.is(Fluids.FLOWING_WATER) && fall.getValue(FlowingFluid.FALLING), "Fall " + frame + " " + fall);
            check(level.isEmptyBlock(base.relative(frame.up, 3)), "Upward leak " + frame);
            for (var side : frame.sides) {
                var pos = base.relative(side);
                var current = level.getFluidState(pos);
                check(!current.isEmpty(), "No lateral flow " + frame + " " + side);
                if (side.getAxis() == frame.south.getAxis()) {
                    var flow = current.getFlow(level, pos);
                    check(flow.get(side.getAxis()) * side.getAxisDirection().getStep() > 0,
                            "Current " + frame + " " + side + " " + flow);
                }
            }
            var grass = base.relative(frame.east, 2);
            var kelp = base.relative(frame.east, -2);
            check(level.getBlockState(grass).is(Blocks.TALL_SEAGRASS)
                    && level.getBlockState(grass.relative(frame.up)).is(Blocks.TALL_SEAGRASS), "Grass growth " + frame);
            check(level.getBlockState(kelp).is(Blocks.KELP_PLANT)
                    && level.getBlockState(kelp.relative(frame.up)).is(Blocks.KELP), "Kelp growth " + frame);
            System.out.println("PLANETS_WATER " + frame.up);
        }
        check(level.getFluidState(ridge(earth, -15).west(2)).is(Fluids.FLOWING_WATER), "East to top");
        check(level.getFluidState(ridge(earth, 15).below(2)).is(Fluids.FLOWING_WATER), "Top to east");
        System.out.println("PLANETS_WATER_CROSS_EDGE");
    }
}
