package dev.sableorbits.imaging.device;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class CameraDevices {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SableOrbits.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SableOrbits.ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableOrbits.ID);

    public static final DeferredBlock<CameraBlock> CAMERA = BLOCKS.register("camera",
            () -> new CameraBlock(BlockBehaviour.Properties.of().strength(3, 6).sound(SoundType.METAL)
                    .noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final Supplier<BlockEntityType<CameraEntity>> ENTITY = ENTITIES.register("camera",
            () -> BlockEntityType.Builder.of(CameraEntity::new, CAMERA.get()).build(null));

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(CAMERA);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
    }

    private CameraDevices() {}
}
