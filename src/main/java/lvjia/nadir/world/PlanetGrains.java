package lvjia.nadir.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.block.ColoredFallingBlock;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A scheduled cell step stays in the planet's live plot even while that plot moves or spins. */
public final class PlanetGrains {
    private PlanetGrains() {}

    public static boolean step(ServerLevel level, BlockPos pos, BlockState grain) {
        var kind = grain.getBlock().getClass();
        // Third-party falling subclasses can carry data or implement their own entity/landing callbacks.
        if (kind != ColoredFallingBlock.class && kind != ConcretePowderBlock.class) return false;
        var center = PlanetAtlas.planetCenter(level, pos);
        if (center == null) return false;
        // No direction at the centre. In an excavated core an unchecked grain would oscillate.
        if (center.equals(pos)) return true;
        var frame = SurfaceFrame.at(center, pos);
        var below = pos.relative(frame.down);
        var displaced = level.getBlockState(below);
        if (displaced.hasBlockEntity() || !FallingBlock.isFree(displaced)) return true;

        var landed = grain;
        if (kind == ConcretePowderBlock.class && !displaced.getFluidState().isEmpty()) {
            // Use the vanilla/NeoForge fluid hydration hook while the displaced fluid is still observable.
            landed = grain.getBlock().getStateForPlacement(
                    new DirectionalPlaceContext(level, below, frame.down, ItemStack.EMPTY, frame.up));
        }
        if (landed == null) return true;
        // Preserve displaced fluid volume (not fragile plant/snow blocks). Powder that solidifies
        // occupies/consumes its contacting fluid; do not create another water source behind it.
        var left = landed.is(grain.getBlock()) ? displaced.getFluidState() : grain.getFluidState();
        if (level.setBlockAndUpdate(below, landed)) level.setBlockAndUpdate(pos, left.createLegacyBlock());
        return true;
    }
}
