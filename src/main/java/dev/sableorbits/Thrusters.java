package dev.sableorbits;

import com.simibubi.create.api.stress.BlockStressValues;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

final class Thrusters {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SableOrbits.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SableOrbits.ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableOrbits.ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, SableOrbits.ID);

    static final DeferredBlock<ThrusterBlock> LAVA = BLOCKS.register("thruster", ThrusterBlock::new);
    static final DeferredBlock<ThrusterBlock> CREATIVE = BLOCKS.register("creative_thruster", ThrusterBlock::new);
    static final Supplier<BlockEntityType<ThrusterEntity>> ENTITY = ENTITIES.register("thruster",
            () -> BlockEntityType.Builder.of(ThrusterEntity::new, LAVA.get(), CREATIVE.get()).build(null));
    static final Supplier<MenuType<ThrusterMenu>> MENU = MENUS.register("thruster",
            () -> new MenuType<>(ThrusterMenu::new, FeatureFlags.DEFAULT_FLAGS));

    static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(LAVA);
        ITEMS.registerSimpleBlockItem(CREATIVE);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(Thrusters::capabilities);
        bus.addListener(Thrusters::stress);
        bus.addListener(Thrusters::creativeTab);
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, ENTITY.get(),
                (engine, side) -> engine.creative() ? null : engine.tank);
    }

    private static void stress(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            BlockStressValues.IMPACTS.register(LAVA.get(), () -> 8);
            BlockStressValues.IMPACTS.register(CREATIVE.get(), () -> 1);
        });
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
            event.accept(LAVA.get());
            event.accept(CREATIVE.get());
        }
    }

    private Thrusters() {}
}
