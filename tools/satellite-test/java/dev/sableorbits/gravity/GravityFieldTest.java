package dev.sableorbits.gravity;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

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
}
