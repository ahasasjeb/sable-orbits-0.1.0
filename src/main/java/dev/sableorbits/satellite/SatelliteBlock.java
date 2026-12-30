package dev.sableorbits.satellite;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class SatelliteBlock extends Block {
    private static final VoxelShape PANEL = box(0, 5, 1, 16, 8, 15);
    private final boolean panel;

    public SatelliteBlock(boolean panel) {
        super(Properties.of().strength(-1, 3_600_000).sound(SoundType.METAL).noOcclusion()
                .pushReaction(PushReaction.BLOCK).noLootTable());
        this.panel = panel;
    }

    /** The preset and player-built kits share these two optical models, not their block IDs. */
    public static boolean isCore(BlockState state) {
        return state.is(SableOrbits.SATELLITE.get()) || state.is(Workshop.CORE.get());
    }

    public static boolean isWing(BlockState state) {
        return state.is(SableOrbits.PANEL.get()) || state.is(Workshop.WING.get());
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        return false;
    }

    @Override
    public boolean canEntityDestroy(BlockState state, BlockGetter level, BlockPos pos, Entity entity) {
        return false;
    }

    @Override
    public void onBlockExploded(BlockState state, Level level, BlockPos pos, Explosion explosion) {
        // Keep the original three blocks even if an explosion explicitly includes them.
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return panel ? PANEL : super.getShape(state, level, pos, context);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown() || !SableOrbits.isSpace(level)) return InteractionResult.PASS;
        if (level instanceof ServerLevel server && Sable.HELPER.getContaining(server, pos) instanceof ServerSubLevel body) {
            var solar = SableOrbits.system(server, SubLevelContainer.getContainer(server));
            if (solar.typeOf(body) != Celestial.SATELLITE) return InteractionResult.PASS;
            player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> new SatelliteMenu(id, solar, body, pos),
                    SableOrbits.SATELLITE.get().getName()));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
