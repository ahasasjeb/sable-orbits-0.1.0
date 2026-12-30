package dev.sableorbits.thruster;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public final class ThrusterBlock extends DirectionalKineticBlock implements IBE<ThrusterEntity> {
    ThrusterBlock() {
        super(Properties.of().strength(3.5f, 6).sound(SoundType.COPPER).noOcclusion().requiresCorrectToolForDrops());
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face == state.getValue(FACING).getOpposite();
    }

    @Override
    public Class<ThrusterEntity> getBlockEntityClass() {
        return ThrusterEntity.class;
    }

    @Override
    public BlockEntityType<ThrusterEntity> getBlockEntityType() {
        return Thrusters.ENTITY.get();
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                               Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Items.LAVA_BUCKET)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && getBlockEntity(level, pos) instanceof ThrusterEntity engine) {
            if (engine.creative() || !engine.fillBucket()) {
                player.displayClientMessage(Component.translatable(engine.creative()
                        ? "thruster.no_fuel" : "thruster.full"), true);
            } else {
                if (!player.hasInfiniteMaterials()) {
                    player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.BUCKET)));
                }
                level.playSound(null, pos, SoundEvents.BUCKET_EMPTY_LAVA, SoundSource.BLOCKS, 1, 1);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!state.is(next.getBlock()) && level instanceof net.minecraft.server.level.ServerLevel server
                && level.getBlockEntity(pos) instanceof ThrusterEntity engine)
            EngineNames.get(server).release(engine);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ThrusterEntity engine) {
            player.openMenu(new SimpleMenuProvider((id, inventory, viewer) -> new ThrusterMenu(id, engine), getName()));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
