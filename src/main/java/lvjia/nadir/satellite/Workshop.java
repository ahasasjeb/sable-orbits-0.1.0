package lvjia.nadir.satellite;

import com.mojang.serialization.Codec;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.joml.Vector3d;

import java.util.function.Supplier;

public final class Workshop {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Nadir.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Nadir.ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Nadir.ID);

    static final Supplier<MenuType<SatelliteMenu>> MENU = MENUS.register("satellite",
            () -> new MenuType<>(SatelliteMenu::new, FeatureFlags.DEFAULT_FLAGS));
    public static final DeferredBlock<Block> FABRICATOR = BLOCKS.register("satellite_fabricator", Fabricator::new);
    public static final DeferredItem<Item> KIT = ITEMS.registerItem("satellite_kit", Kit::new, new Item.Properties().stacksTo(1));
    static final DeferredBlock<Block> CORE = BLOCKS.register("satellite_core", () -> new Part(false));
    static final DeferredBlock<Block> WING = BLOCKS.register("satellite_wing", () -> new Part(true));
    static final SubLevelLoadingTicketType<String> TICKET = SubLevelLoadingTicketType.create(
            ResourceLocation.fromNamespaceAndPath(Nadir.ID, "spacecraft"), Codec.STRING);

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(FABRICATOR);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        MENUS.register(bus);
    }

    static final class Fabricator extends Block {
        static final IntegerProperty IRON = IntegerProperty.create("iron", 0, 12);
        private static final VoxelShape TRAY = Shapes.or(box(0, 0, 0, 16, 11, 16),
                box(0, 11, 0, 2, 16, 16), box(14, 11, 0, 16, 16, 16),
                box(2, 11, 0, 14, 16, 2), box(2, 11, 14, 14, 16, 16));

        Fabricator() {
            super(Properties.of().strength(3, 6).sound(SoundType.METAL).noOcclusion());
            registerDefaultState(defaultBlockState().setValue(IRON, 0));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(IRON);
        }

        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return TRAY;
        }

        @Override protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
            if (level instanceof ServerLevel server && entity instanceof ItemEntity item && !item.isRemoved()
                    && item.getItem().is(Items.IRON_BLOCK)) {
                var stack = item.getItem().copy();
                feed(server, pos, stack, null);
                if (stack.isEmpty()) item.discard();
                else item.setItem(stack);
            }
        }

        @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
            if (!stack.isEmpty() && !stack.is(Items.IRON_BLOCK)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if (level instanceof ServerLevel server) feed(server, pos, player.isCreative() ? stack.copy() : stack, player);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        private void feed(ServerLevel level, BlockPos pos, ItemStack input, Player player) {
            BlockState state = level.getBlockState(pos);
            if (!state.is(this)) return;
            int stored = state.getValue(IRON);
            int take = Math.min(13 - stored, input.getCount());
            int total = stored + take;
            if (take > 0) {
                input.shrink(take);
                level.setBlockAndUpdate(pos, state.setValue(IRON, total % 13));
            }
            if (total == 13) {
                var output = new ItemStack(KIT.get());
                if (player == null || !player.addItem(output)) popResource(level, pos.above(), output);
                level.playSound(null, pos, SatelliteSounds.FABRICATE.get(), SoundSource.BLOCKS, 0.8f, 1);
            } else if (player != null) {
                player.displayClientMessage(Component.translatable("satellite.materials", total), true);
            }
        }

        @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            if (!next.is(this) && state.getValue(IRON) > 0 && !moving)
                popResource(level, pos, new ItemStack(Items.IRON_BLOCK, state.getValue(IRON)));
            super.onRemove(state, level, pos, next, moving);
        }
    }

    private static final class Kit extends Item {
        Kit(Properties properties) { super(properties); }

        @Override public boolean isBarVisible(ItemStack stack) {
            return stack.has(DataComponents.CUSTOM_DATA);
        }

        @Override public int getBarWidth(ItemStack stack) {
            return (int) Math.round(13 * storedCharge(stack) / PowerBus.CAPACITY);
        }

        @Override public int getBarColor(ItemStack stack) {
            return storedCharge(stack) < PowerBus.CAPACITY * 0.15 ? 0xcc4333 : 0x63bb45;
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack held = player.getItemInHand(hand);
            if (level instanceof ServerLevel server) {
                var point = player.getEyePosition().add(player.getLookAngle().scale(4.5));
                if (!Nadir.COMPUTERS || !player.mayBuild() || !PlanetaryWorld.inOrbit(player)
                        || !server.mayInteract(player, BlockPos.containing(point))
                        || !deploy(server, new Vector3d(point.x, point.y, point.z), held, OrbitalSpace.offset(player))) {
                    player.displayClientMessage(Component.translatable(Nadir.COMPUTERS
                            ? "satellite.space_only" : "satellite.no_cc"), true);
                    return InteractionResultHolder.fail(held);
                }
                held.consume(1, player);
                player.displayClientMessage(Component.translatable("satellite.blank"), true);
            }
            return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
        }
    }

    static double storedCharge(ItemStack kit) {
        var data = kit.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        double charge = data.contains("charge") ? data.getDouble("charge") : PowerBus.CAPACITY;
        return Double.isFinite(charge) ? Math.clamp(charge, 0, PowerBus.CAPACITY) : 0;
    }

    static boolean deploy(ServerLevel level, Vector3d center, ItemStack kit) {
        return deploy(level, center, kit, 0);
    }

    private static boolean deploy(ServerLevel level, Vector3d center, ItemStack kit, double offset) {
        if (!Nadir.COMPUTERS || !PlanetaryWorld.inOrbit(level, center.x, center.z) || !center.isFinite()) return false;
        var container = SubLevelContainer.getContainer(level);
        var area = new AABB(center.x - 1.6, center.y - 0.6, center.z - 0.6, center.x + 1.6, center.y + 0.6, center.z + 0.6);
        if (container == null || !level.getWorldBorder().isWithinBounds(area)
                || area.minY < level.getMinBuildHeight() || area.maxY > level.getMaxBuildHeight()
                || !level.noCollision(area)) return false;
        int side = 1 << container.getLogSideLength();
        if (container.getOccupancy().nextClearBit(0) >= side * side) return false;
        for (var other : container.getAllSubLevels()) {
            if (!other.isRemoved() && other.boundingBox().intersects(area)) return false;
        }
        var system = Nadir.system(level, container);
        var pose = new Pose3d();
        pose.position().set(center);
        var body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        body.setName("satellite_kit");
        container.addForceLoadTicket(body, TICKET, "kit");
        var plot = body.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        var anchor = plot.getCenterBlock();
        level.setBlockAndUpdate(anchor, CORE.get().defaultBlockState());
        level.setBlockAndUpdate(anchor.west(), WING.get().defaultBlockState());
        level.setBlockAndUpdate(anchor.east(), WING.get().defaultBlockState());
        system.users.add(body.getUniqueId(), storedCharge(kit));
        var actual = body.logicalPose();
        actual.rotationPoint().set(body.getMassTracker().getCenterOfMass());
        actual.position().set(center);
        container.physicsSystem().getPipeline().teleport(body, center, actual.orientation());
        OrbitalSpace.attach(body, offset);
        body.updateLastPose();
        body.updateBoundingBox();
        body.forceUpdateGlobalBounds();
        return true;
    }

    private static final class Part extends Block {
        private final boolean wing;
        Part(boolean wing) {
            super(Properties.of().strength(5, 6).pushReaction(PushReaction.BLOCK).sound(SoundType.METAL)
                    .noLootTable().noOcclusion());
            this.wing = wing;
        }

        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return wing ? box(0, 5, 1, 16, 8, 15) : super.getShape(state, level, pos, context);
        }

        @Override public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                                      boolean harvest, FluidState fluid) {
            Satellite flight = null;
            if (level instanceof ServerLevel server && !player.isCreative() && harvest
                    && Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body) {
                var solar = Nadir.system(server, SubLevelContainer.getContainer(server));
                flight = solar.users.craft.get(body.getUniqueId());
            }
            if (!super.onDestroyedByPlayer(state, level, pos, player, harvest, fluid)) return false;
            if (flight != null) {
                var kit = new ItemStack(KIT.get());
                double stored = flight.power.charge;
                CustomData.update(DataComponents.CUSTOM_DATA, kit, data -> data.putDouble("charge", stored));
                if (!player.addItem(kit)) player.drop(kit, false);
            }
            return true;
        }

        @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            if (!state.is(next.getBlock()) && level instanceof ServerLevel server
                    && Sable.HELPER.getContaining(level, pos) instanceof ServerSubLevel body) {
                var container = SubLevelContainer.getContainer(server);
                var solar = Nadir.system(server, container);
                if (solar.users.remove(body.getUniqueId())) {
                    container.removeForceLoadTicket(body, TICKET, "kit");
                    BlockPos anchor = body.getPlot().getCenterBlock();
                    // Remove the other two hardware parts once. Never consume the player's payload.
                    for (BlockPos part : new BlockPos[]{anchor.west(), anchor.east(), anchor}) {
                        if (!part.equals(pos) && level.getBlockState(part).getBlock() instanceof Part)
                            level.removeBlock(part, false);
                    }
                }
            }
            super.onRemove(state, level, pos, next, moving);
        }
    }
}
