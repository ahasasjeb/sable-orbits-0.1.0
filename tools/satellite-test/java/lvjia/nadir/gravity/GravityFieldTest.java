package lvjia.nadir.gravity;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Exercise vanilla Entity.getGravity, not just the standalone flood fill. */
public final class GravityFieldTest {
    public static void run(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(4, 6, 4));
        var probe = new ItemEntity(level, at.getX() + 0.5, at.getY() + 1.5, at.getZ() + 0.5,
                new ItemStack(Items.IRON_INGOT));
        double baseline = probe.getGravity();
        h.assertTrue(baseline > 0, "Expected overworld gravity");
        var state = GravityDevices.GENERATOR.get().defaultBlockState();
        level.setBlockAndUpdate(at, state);
        var generator = (GravityGenerator) level.getBlockEntity(at);
        generator.configure(true, GravityGenerator.Mode.OPEN, 4, 50);
        GravityGenerator.tick(level, at, state, generator);
        h.assertTrue(generator.serial > 0 && generator.open(), "Gravity ID or mode");
        h.assertTrue(Math.abs(probe.getGravity() - baseline * 0.5) < 1e-8, "Open gravity");
        probe.setPos(at.getX() + 4.5, at.getY() + 1.5, at.getZ() + 0.5);
        h.assertTrue(probe.getGravity() == baseline, "Field escaped sphere");
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 1, -1), at.offset(1, 3, 1))) {
            boolean inside = p.equals(at.above()) || p.equals(at.above(2));
            level.setBlockAndUpdate(p, (inside ? Blocks.AIR : Blocks.GLASS).defaultBlockState());
        }
        generator.configure(true, GravityGenerator.Mode.SEALED, 4, 150);
        GravityGenerator.tick(level, at, state, generator);
        h.assertTrue(!generator.open() && generator.cells() == 2, "Sealed chamber mask");
        probe.setPos(at.getX() + 0.5, at.getY() + 1.5, at.getZ() + 0.5);
        h.assertTrue(Math.abs(probe.getGravity() - baseline * 1.5) < 1e-8, "Sealed gravity");
        probe.setPos(at.getX() + 2.5, at.getY() + 1.5, at.getZ() + 0.5);
        h.assertTrue(probe.getGravity() == baseline, "Gravity leaked outside hull");
        level.removeBlock(at.above(3), false);
        generator.configure(true, GravityGenerator.Mode.AUTO, 4, 150);
        GravityGenerator.tick(level, at, state, generator);
        h.assertTrue(generator.open(), "Automatic mode failed to switch on breach");
        level.removeBlock(at, false);
        h.assertTrue(probe.getGravity() == baseline, "Unregistered gravity retained");
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 1, -1), at.offset(1, 3, 1))) level.removeBlock(p, false);
        System.out.println("GRAVITY_FIELDS open + sealed + breach + removal passed");
    }

    public static void runPlot(GameTestHelper h, ServerSubLevelContainer container) {
        var level = container.getLevel();
        var pose = new Pose3d();
        pose.position().set(400, 192, 400);
        var body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        try {
            var plot = body.getPlot();
            var center = plot.getCenterBlock();
            // Sable expands two blocks around edits. Keep the generator just
            // inside that limit, then extend its room into the next chunk.
            var at = center.offset(13 - (center.getX() & 15), 0, 8 - (center.getZ() & 15));
            var left = new ChunkPos(at);
            var right = new ChunkPos(at.east(3));
            if (container.getChunk(left) == null) plot.newEmptyChunk(left);
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            level.setBlock(at, GravityDevices.GENERATOR.get().defaultBlockState(), flags);
            var generator = (GravityGenerator) level.getBlockEntity(at);
            generator.configure(true, GravityGenerator.Mode.AUTO, 4, 100);
            var scan = new GravityVolume();
            level.setBlock(at.above(3), Blocks.GLASS.defaultBlockState(), flags);
            h.assertTrue(container.getChunk(right) == null, "Neighbour unexpectedly loaded");
            h.assertTrue(generator.scan(level, scan).isEmpty(), "Unknown plot chunk sealed a room");
            h.assertTrue(container.getChunk(right) == null, "Room scan loaded an unknown plot chunk");
            plot.newEmptyChunk(right);
            for (var p : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(4, 3, 1))) {
                if (p.equals(at)) continue;
                int dx = p.getX() - at.getX(), dy = p.getY() - at.getY(), dz = p.getZ() - at.getZ();
                boolean inside = dx >= 0 && dx <= 3 && dy >= 1 && dy <= 2 && dz == 0;
                level.setBlock(p, (inside ? Blocks.AIR : Blocks.GLASS).defaultBlockState(), flags);
            }
            var door = at.offset(4, 2, 0);
            var closed = Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, false);
            level.setBlock(door, closed, flags);
            h.assertTrue(generator.scan(level, scan).cardinality() == 8, "Cross-chunk room failed to seal");
            level.setBlock(door, closed.setValue(BlockStateProperties.OPEN, true), flags);
            h.assertTrue(generator.scan(level, scan).isEmpty(), "Open trapdoor did not breach cached chunk");
            level.setBlock(door, closed, flags);
            body.logicalPose().position().add(8, 2, 6);
            body.logicalPose().orientation().rotateY(0.7);
            h.assertTrue(generator.scan(level, scan).cardinality() == 8, "Movement changed local room scan");
            VacuumFlightTest.run(h, container, body, generator);
            System.out.println("GRAVITY_PLOT_CHUNKS unknown + load + cross-chunk + door + pose passed");
        } finally {
            container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        }
    }
}
