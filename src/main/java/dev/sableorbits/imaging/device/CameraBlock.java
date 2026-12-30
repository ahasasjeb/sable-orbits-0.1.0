package dev.sableorbits.imaging.device;

import com.mojang.serialization.MapCodec;
import dev.ryanhcode.sable.api.block.BlockSubLevelAssemblyListener;
import dev.sableorbits.imaging.CameraFrame;
import dev.sableorbits.imaging.PhotoPrint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class CameraBlock extends BaseEntityBlock implements BlockSubLevelAssemblyListener {
    private static final MapCodec<CameraBlock> CODEC = simpleCodec(CameraBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    private static final VoxelShape[] SHAPES = new VoxelShape[6];

    static {
        for (Direction facing : Direction.values()) SHAPES[facing.ordinal()] = Shapes.or(
                section(facing, 0, 15, 16), section(facing, 1, 6, 15), section(facing, 3, 0, 6));
    }

    CameraBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    // The model is symmetric about the lens axis, so its three outline boxes only need axis permutations.
    private static VoxelShape section(Direction facing, int a, int from, int to) {
        int b = 16 - a;
        return switch (facing) {
            case NORTH -> box(a, a, from, b, b, to);
            case SOUTH -> box(a, a, 16 - to, b, b, 16 - from);
            case WEST -> box(from, a, a, to, b, b);
            case EAST -> box(16 - to, a, a, 16 - from, b, b);
            case DOWN -> box(a, from, a, b, to, b);
            case UP -> box(a, 16 - to, a, b, 16 - from, b);
        };
    }

    @Override protected MapCodec<CameraBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).ordinal()];
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CameraEntity(pos, state);
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, CameraDevices.ENTITY.get(), CameraEntity::tick);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                            Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof CameraEntity camera) {
            try {
                String device = camera.id();
                if (player.isShiftKeyDown()) {
                    var print = camera.camera().printable();
                    if (print == null) player.displayClientMessage(Component.translatable("camera.empty"), true);
                    else {
                        var photo = PhotoPrint.item(print);
                        if (!player.addItem(photo)) popResource(server, pos, photo);
                        player.displayClientMessage(Component.translatable("camera.printed", device, print.getInt("id")), true);
                    }
                } else {
                    int id = camera.capture(CameraFrame.Band.OPTICAL, 640, 360, 60, 0, 0, 0);
                    player.displayClientMessage(Component.translatable("camera.capture", device, id), true);
                }
            } catch (IllegalArgumentException problem) {
                player.displayClientMessage(Component.translatable("camera.failure", problem.getMessage()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level instanceof ServerLevel server)
            CameraRegistry.get(server).removeAt(CameraRegistry.Owner.of(server, pos));
        super.onRemove(state, level, pos, next, moving);
    }

    @Override public void beforeMove(ServerLevel from, ServerLevel to, BlockState state, BlockPos old, BlockPos next) {
        if (from.getBlockEntity(old) instanceof CameraEntity camera) camera.beforeMove(from);
    }

    @Override public void afterMove(ServerLevel from, ServerLevel to, BlockState state, BlockPos old, BlockPos next) {
        if (to.getBlockEntity(next) instanceof CameraEntity camera) camera.afterMove(from, old, to);
    }
}
