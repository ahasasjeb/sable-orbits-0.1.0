package lvjia.nadir.imaging.scene;

import lvjia.nadir.thruster.ThrusterBlock;
import lvjia.nadir.thruster.ThrusterEntity;
import lvjia.nadir.universe.SolarPlasmaBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.common.Tags;

import java.util.List;

/** Server-visible outline geometry and optical material; no client block-model/skin/particle claims. */
record BlockAppearance(List<AABB> boxes, Material material, boolean full, int nozzleMask, float outputHeat) {
    record Material(int color, float opacity, boolean luminous, float thermal) {
        Material(int color, float opacity, boolean luminous) {
            this(color, opacity, luminous, luminous ? 1 : 0);
        }
        Material withThermal(float heat) {
            return thermal == heat ? this : new Material(color, opacity, luminous, heat);
        }
    }
    BlockAppearance(List<AABB> boxes, Material material, boolean full) {
        this(boxes, material, full, 0, 0);
    }

    // Average granulation in each exposed cell using optical solar atlas
    // colours. Vary the local brightness without splitting the hidden mesh.
    private static final int[][] PLASMA = {
            {0x962910, 0xba330d, 0xcb380c},
            {0xffa514, 0xffb019, 0xffba1e},
            {0xffd339, 0xffe267, 0xffea86}
    };

    Material opticalSurface(BlockState state, BlockPos pos) {
        if (!(state.getBlock() instanceof SolarPlasmaBlock) || !material.luminous) return material.withThermal(0);
        int heat = state.getValue(SolarPlasmaBlock.HEAT);
        int shade = Math.floorMod(state.getSeed(pos), 3);
        return new Material(PLASMA[heat - 1][shade], 1, true, 0);
    }

    Material nozzleMaterial() {
        return material.withThermal(Math.max(material.thermal(), outputHeat));
    }

    static float fromLight(int emission) { return Math.clamp(emission, 0, 15) / 15f; }
    static float fromOutput(int output) { return Math.clamp(output, 0, 100) / 100f; }
    static int nozzleMask(Direction facing) {
        return switch (facing) {
            case SOUTH -> 1;
            case EAST -> 2;
            case NORTH -> 4;
            case WEST -> 8;
            case UP -> 16;
            case DOWN -> 32;
        };
    }
    static final AABB UNIT = new AABB(0, 0, 0, 1, 1, 1);
    static final BlockAppearance NONE = new BlockAppearance(List.of(), new Material(0, 0, false), false);
    static boolean potentiallyVisible(BlockState state) {
        return !state.isAir() && (state.getRenderShape() != RenderShape.INVISIBLE || !state.getFluidState().isEmpty());
    }
    // Block entities / dynamic shapes may depend on mutable state. Sample them during exposure,
    // with read access limited to chunks that already exist (never construct a block entity).
    static boolean needsShutterSample(BlockState s) {
        return s.getRenderShape() != RenderShape.INVISIBLE && (s.hasBlockEntity() || s.getBlock().hasDynamicShape()
                || s.hasDynamicLightEmission() || s.getBlock() instanceof ThrusterBlock);
    }
    static BlockAppearance sample(BlockState state, BlockGetter blocks, BlockPos pos) {
        if (state.getRenderShape() == RenderShape.INVISIBLE || state.isAir()) return NONE;
        var shape = state.getShape(blocks, pos);
        if (shape.isEmpty()) {
            // A visible model with no selectable geometry (e.g. a decorative plant).
            shape = state.getVisualShape(blocks, pos, CollisionContext.empty());
            // Non-solid decorative models with no server outline still have a representation.
            // Keep their cell permeable; do not turn a plant into an opaque full-block wall.
            if (shape.isEmpty()) {
                shape = Shapes.or(Shapes.box(.48, 0, .10, .52, .85, .90), Shapes.box(.10, 0, .48, .90, .85, .52));
                if (lvjia.nadir.world.SurfaceBlocks.upright(state)) {
                    shape = lvjia.nadir.world.SurfaceBlocks.orient(shape, lvjia.nadir.world.SurfaceFrame.at(blocks,pos));
                }
            }
        }
        var map = state.getMapColor(blocks, pos);
        int rgb = map == MapColor.NONE ? 0xa9a9a9 : map.col;
        float alpha = 1;
        if (state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES)) {
            if (state.is(Tags.Blocks.GLASS_BLOCKS_COLORLESS) || state.is(Tags.Blocks.GLASS_PANES_COLORLESS)) {
                alpha = 0.17f;
                rgb = 0xb9d4d9;
            } else if (state.is(Blocks.TINTED_GLASS)) {
                alpha = 0.64f;
                rgb = 0x483b55;
            } else alpha = 0.37f;
        } else if (state.is(Blocks.ICE) || state.is(Blocks.FROSTED_ICE)) alpha = 0.62f;
        else if (state.is(BlockTags.LEAVES)) alpha = 0.83f;
        if (state.is(BlockTags.LEAVES) && map == MapColor.NONE) rgb = 0x6e933a;
        // Preserve the existing optical/UV appearance; infrared uses all actual
        // emitted light levels (including NeoForge's position-dependent emitters).
        var mat = new Material(rgb, alpha, state.getLightEmission() >= 12,
                fromLight(state.getLightEmission(blocks, pos)));
        int nozzle = 0;
        float output = 0;
        // The actual running output, not throttle, fuel or requested speed. This
        // branch is shutter-sampled on the server thread, never given a live BE
        // by the worker. Only the exposed nozzle-facing surface receives it.
        if (state.getBlock() instanceof ThrusterBlock && blocks.getBlockEntity(pos) instanceof ThrusterEntity engine) {
            output = fromOutput(engine.output());
            if (output > 0) nozzle = nozzleMask(state.getValue(ThrusterBlock.FACING));
        }
        var boxes = shape == Shapes.block() ? List.of(UNIT) : List.copyOf(shape.toAabbs());
        return new BlockAppearance(boxes, mat, boxes.size() == 1 && boxes.getFirst().equals(UNIT), nozzle, output);
    }
}
