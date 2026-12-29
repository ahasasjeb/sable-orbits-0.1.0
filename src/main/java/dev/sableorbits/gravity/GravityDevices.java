package dev.sableorbits.gravity;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class GravityDevices {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SableOrbits.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SableOrbits.ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableOrbits.ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, SableOrbits.ID);

    public static final DeferredBlock<GravityBlock> GENERATOR = BLOCKS.register("gravity_generator",
            () -> new GravityBlock(BlockBehaviour.Properties.of().strength(4, 8).sound(SoundType.METAL)
                    .requiresCorrectToolForDrops().lightLevel(state -> 6)));
    static final Supplier<BlockEntityType<GravityGenerator>> GENERATOR_ENTITY = ENTITIES.register("gravity_generator",
            () -> BlockEntityType.Builder.of(GravityGenerator::new, GENERATOR.get()).build(null));
    static final Supplier<MenuType<GravityMenu>> GENERATOR_MENU = MENUS.register("gravity_generator",
            () -> new MenuType<>(GravityMenu::new, FeatureFlags.DEFAULT_FLAGS));

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(GENERATOR);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        GravityFields.TYPES.register(bus);
        if (SableOrbits.COMPUTERS) bus.addListener(GravityPeripheral::register);
    }

    private GravityDevices() {}
}
