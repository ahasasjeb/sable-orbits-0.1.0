package dev.sableorbits;

import dev.sableorbits.gravity.GravityDevices;
import dev.sableorbits.imaging.PhotoPrinter;
import dev.sableorbits.imaging.device.CameraDevices;
import dev.sableorbits.satellite.Workshop;
import dev.sableorbits.thruster.Thrusters;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class EquipmentTab {
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, SableOrbits.ID);

    static void register(IEventBus bus) {
        TABS.register("equipment", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.sable_orbits.equipment"))
                .icon(() -> Thrusters.LAVA.get().asItem().getDefaultInstance())
                .displayItems((params, output) -> {
                    output.accept(Thrusters.LAVA.get());
                    output.accept(Thrusters.CREATIVE.get());
                    output.accept(GravityDevices.GENERATOR.get());
                    output.accept(Workshop.FABRICATOR.get());
                    output.accept(Workshop.KIT.get());
                    output.accept(CameraDevices.CAMERA.get());
                    output.accept(PhotoPrinter.BLOCK.get());
                }).build());
        TABS.register(bus);
    }

    private EquipmentTab() {}
}
