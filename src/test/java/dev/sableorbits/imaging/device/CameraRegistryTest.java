package dev.sableorbits.imaging.device;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CameraRegistryTest {
    private static CameraRegistry.Owner world(String dimension, int x) {
        return new CameraRegistry.Owner(dimension, null, new BlockPos(x, 64, 0).asLong());
    }

    private static CameraRegistry.Owner mounted(String dimension, UUID plot) {
        return new CameraRegistry.Owner(dimension, plot, new BlockPos(1, 2, 3).asLong());
    }

    // The printable preview is independent of the PNG cache and follows the actual device.
    private static void photo(CameraRegistry.Device device) {
        var print = new CompoundTag();
        print.putInt("id", 8);
        print.putLong("tick", 120);
        print.putString("band", "optical");
        print.putByteArray("pixels", new byte[160 * 90 * 3]);
        var record = new CompoundTag();
        record.put("print", print);
        device.camera.loadPrint(record);
    }

    @Test void copiedTagsAndReleasedReservationsCannotInheritIdentityOrPhotos() {
        var registry = new CameraRegistry();
        var origin = world("minecraft:overworld", 0);
        var other = world("minecraft:overworld", 1);
        var remote = world("minecraft:the_nether", 0);
        var first = registry.claim(0, null, origin);
        photo(first);

        assertSame(first, registry.claim(first.serial, first.identity, origin));
        var clone = registry.claim(first.serial, first.identity, other);
        var across = registry.claim(first.serial, first.identity, remote);
        assertNotEquals(first.id(), clone.id());
        assertNotEquals(first.identity, clone.identity);
        assertNotEquals(clone.id(), across.id());
        assertNull(clone.camera.printable());
        assertNull(across.camera.printable());
        assertNotNull(first.camera.printable());

        registry.removeAt(origin);
        assertNull(first.camera.printable());
        var replacement = registry.claim(first.serial, first.identity, origin);
        assertNotEquals(first.id(), replacement.id());
        assertNotEquals(first.identity, replacement.identity);
        assertNull(replacement.camera.printable());
    }

    @Test void onlyAssemblyTransferPreservesIdentityAlbumAndSurvivesOldSourceRemoval() {
        var registry = new CameraRegistry();
        var origin = world("minecraft:overworld", 5);
        var plot = UUID.randomUUID();
        var destination = mounted("sable_orbits:space", plot);
        var device = registry.claim(0, null, origin);
        photo(device);
        assertNull(registry.move(device.serial, UUID.randomUUID(), origin, destination));
        assertNull(registry.move(device.serial, device.identity, world("minecraft:overworld", 4), destination));

        var transferred = registry.move(device.serial, device.identity, origin, destination);
        assertSame(device, transferred);
        registry.removeAt(origin); // Sable clears the source only after its afterMove callback.
        assertSame(device, registry.claim(device.serial, device.identity, destination)); // fresh BE after an ordinary unload
        assertEquals(8, device.camera.printable().getInt("id"));

        // A recycled physical storage slot is not the same plot, even with identical local coordinates.
        var recycled = mounted("sable_orbits:space", UUID.randomUUID());
        var copy = registry.claim(device.serial, device.identity, recycled);
        assertNotSame(device, copy);
        assertNull(copy.camera.printable());
        registry.removePlot("minecraft:overworld", plot); // same UUID in another dimension does not own this camera
        assertTrue(registry.owns(device, destination));
        registry.removePlot("sable_orbits:space", plot);
        assertFalse(registry.owns(device, destination));
        assertNull(device.camera.printable());
        assertTrue(registry.owns(copy, recycled));
    }

    @Test void saveRoundtripRetainsDeviceAndLatestPrintAndNeverReusesRetiredIds() {
        var registry = new CameraRegistry();
        var origin = world("minecraft:overworld", 3);
        var retired = registry.claim(0, null, world("minecraft:overworld", 4));
        var device = registry.claim(0, null, origin);
        photo(device);
        registry.removeAt(world("minecraft:overworld", 4));

        var restored = CameraRegistry.load(registry.save(new CompoundTag(), null), null);
        var same = restored.claim(device.serial, device.identity, origin);
        assertEquals(device.id(), same.id());
        assertEquals(device.identity, same.identity);
        assertEquals(120L, same.camera.printable().getLong("tick"));
        var fresh = restored.claim(retired.serial, retired.identity, world("minecraft:overworld", 4));
        assertTrue(fresh.serial > device.serial);
        assertNull(fresh.camera.printable());

        restored.removeAt(origin);
        var afterRemoval = CameraRegistry.load(restored.save(new CompoundTag(), null), null);
        var newer = afterRemoval.claim(device.serial, device.identity, origin);
        assertNotEquals(device.id(), newer.id());
        assertNull(newer.camera.printable());
    }
}
