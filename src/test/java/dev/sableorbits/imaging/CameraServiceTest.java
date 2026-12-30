package dev.sableorbits.imaging;

import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.BusBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CameraServiceTest {
    private static CompoundTag savedPrint(int id) {
        var print = new CompoundTag();
        print.putInt("id", id);
        print.putLong("tick", 120);
        print.putString("band", "optical");
        print.putByteArray("pixels", new byte[CameraFrame.PRINT_BYTES]);
        var tag = new CompoundTag();
        tag.put("print", print);
        return tag;
    }

    @Test void standaloneAndSatelliteAlbumsUseSameFormatWithoutCrossTalk() {
        var ground = new Camera();
        var satellite = new SatelliteCamera();
        ground.loadPrint(savedPrint(4));
        satellite.loadPrint(savedPrint(7));
        assertEquals(4, ground.printable().getInt("id"));
        assertEquals(7, satellite.printable().getInt("id"));
        assertFalse(ground.newPrint());
        assertFalse(satellite.newPrint());
        assertThrows(IllegalArgumentException.class, () -> ground.read(4, 1));
        assertThrows(IllegalArgumentException.class, () -> satellite.readPixels(7,0,0,1,1));

        ground.discard();
        assertNull(ground.printable());
        assertEquals(7, satellite.printable().getInt("id"));
        var restored = new Camera();
        restored.loadPrint(savedPrint(4));
        assertEquals(savedPrint(4).getCompound("print"), restored.printable());
    }

    @Test void actualNeoForgeBusCanRegisterBothLifecycleSubscribers() {
        // In NeoForge an event subscriber cannot inherit any @SubscribeEvent methods.
        // Ensure the extracted Camera and the satellite specialization can coexist.
        var bus = BusBuilder.builder().build();
        assertDoesNotThrow(() -> bus.register(Camera.Lifecycle.class));
        assertDoesNotThrow(() -> bus.register(SatelliteCamera.class));
    }
}
