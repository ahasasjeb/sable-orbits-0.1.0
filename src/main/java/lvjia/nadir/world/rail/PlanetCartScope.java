package lvjia.nadir.world.rail;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import lvjia.nadir.world.SurfaceFrame;

/** Never take over a third-party vehicle's overridden controller, even when it reuses a vanilla type. */
public final class PlanetCartScope {
    private PlanetCartScope() {}
    public static boolean stock(AbstractMinecart cart) {
        var type=cart.getType();
        var impl=cart.getClass();
        return type==EntityType.MINECART && impl==Minecart.class
                || type==EntityType.CHEST_MINECART && impl==MinecartChest.class
                || type==EntityType.FURNACE_MINECART && impl==MinecartFurnace.class
                || type==EntityType.HOPPER_MINECART && impl==MinecartHopper.class
                || type==EntityType.COMMAND_BLOCK_MINECART && impl==MinecartCommandBlock.class
                || type==EntityType.SPAWNER_MINECART && impl==MinecartSpawner.class
                || type==EntityType.TNT_MINECART && impl==MinecartTNT.class;
    }
    public static boolean stockRail(BlockState s) {
        return s.is(Blocks.RAIL) || s.is(Blocks.POWERED_RAIL) || s.is(Blocks.DETECTOR_RAIL) || s.is(Blocks.ACTIVATOR_RAIL);
    }

    /** Mod rail callbacks can implement an entirely different controller (e.g. Create's controller rail).
     * Leave those combinations to their original hook, including when the axle is above a slope. */
    static boolean hasForeignRail(Level level, BlockPos cell, SurfaceFrame frame) {
        var here=level.getBlockState(cell);
        if (BaseRailBlock.isRail(here)) return !stockRail(here);
        var below=level.getBlockState(cell.relative(frame.down));
        if (BaseRailBlock.isRail(below)) return !stockRail(below);
        if (frame==SurfaceFrame.TOP) return false;
        var vanilla=level.getBlockState(cell.below());
        return BaseRailBlock.isRail(vanilla) && !stockRail(vanilla);
    }
    public static boolean stockItem(ItemStack stack) {
        return stack.is(Items.MINECART) || stack.is(Items.CHEST_MINECART) || stack.is(Items.FURNACE_MINECART)
                || stack.is(Items.HOPPER_MINECART) || stack.is(Items.COMMAND_BLOCK_MINECART) || stack.is(Items.TNT_MINECART);
    }
}
