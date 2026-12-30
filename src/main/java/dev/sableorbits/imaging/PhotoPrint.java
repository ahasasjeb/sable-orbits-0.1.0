package dev.sableorbits.imaging;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

public final class PhotoPrint extends Block implements EntityBlock {
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableOrbits.ID);
    public static final DeferredBlock<PhotoPrint> BLOCK = PhotoPrinter.BLOCKS.register("photo", PhotoPrint::new);
    static final Supplier<BlockEntityType<Print>> ENTITY = ENTITIES.register("photo",
            () -> BlockEntityType.Builder.of(Print::new, BLOCK.get()).build(null));
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    static void register(IEventBus bus) {
        PhotoPrinter.ITEMS.registerSimpleBlockItem(BLOCK, new Item.Properties().stacksTo(1));
        ENTITIES.register(bus);
    }

    private PhotoPrint() {
        super(Properties.of().instabreak().sound(SoundType.WOOL).noCollission().noOcclusion()
                .pushReaction(PushReaction.DESTROY));
    }

    static ItemStack item(CompoundTag data) {
        var stack = new ItemStack(BLOCK.get());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        var band = Component.translatable("photo.band." + data.getString("band"));
        stack.set(DataComponents.ITEM_NAME, Component.translatable("photo.title", band, data.getInt("id")));
        return stack;
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var face = context.getClickedFace();
        return face.getAxis().isHorizontal() ? defaultBlockState().setValue(FACING, face) : null;
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        var face = state.getValue(FACING);
        var wall = pos.relative(face.getOpposite());
        return level.getBlockState(wall).isFaceSturdy(level, wall, face);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos other) {
        return direction == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos)
                ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> box(0, 3, 15, 16, 13, 16);
            case SOUTH -> box(0, 3, 0, 16, 13, 1);
            case EAST -> box(0, 3, 0, 1, 13, 16);
            default -> box(15, 3, 0, 16, 13, 16);
        };
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Print(pos, state);
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.getBlockEntity(pos) instanceof Print print) {
            var data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null) print.read(data.copyTag());
            print.setChanged();
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof Print print && print.data != null
                ? List.of(item(print.data)) : List.of();
    }

    @Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return level.getBlockEntity(pos) instanceof Print print && print.data != null ? item(print.data) : ItemStack.EMPTY;
    }

    /** Pixel arrays are immutable after loading. Cache the hash once, outside the render loop. */
    static final class Pixels {
        final byte[] rgb;
        private final int hash;

        Pixels(byte[] rgb) {
            this.rgb = rgb;
            hash = Arrays.hashCode(rgb);
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            return this == other || other instanceof Pixels p && hash == p.hash && Arrays.equals(rgb, p.rgb);
        }
    }

    public static final class Print extends BlockEntity {
        private CompoundTag data;
        Pixels pixels;

        Print(BlockPos pos, BlockState state) {
            super(ENTITY.get(), pos, state);
        }

        private void read(CompoundTag tag) {
            data = SatelliteCamera.validPrint(tag) ? tag : null;
            pixels = data == null ? null : new Pixels(data.getByteArray("pixels"));
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
            super.loadAdditional(tag, provider);
            read(tag.getCompound("photo"));
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
            super.saveAdditional(tag, provider);
            if (data != null) tag.put("photo", data);
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
            return saveWithoutMetadata(provider);
        }

        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
