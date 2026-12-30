package dev.sableorbits.satellite;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CameraPersistenceTest {
    private static CompoundTag savedPrint() {
        var print = new CompoundTag();
        print.putInt("id", 51);
        print.putLong("tick", 100);
        print.putString("band", "optical");
        print.putByteArray("pixels", new byte[160 * 90 * 3]);
        var tag = new CompoundTag();
        tag.put("print", print);
        return tag;
    }

    @Test void naturalSatelliteDeletionPersists() {
        var craft = Satellite.load(savedPrint(), null);
        assertNotNull(craft.camera.printable());
        craft.setDirty(false);
        craft.discardCamera();
        assertTrue(craft.isDirty());
        assertNull(craft.camera.printable());
        var stored = craft.save(new CompoundTag(), null);
        assertFalse(stored.contains("print"));
        assertNull(Satellite.load(stored, null).camera.printable());
    }

    @Test void playerSatelliteDeletionDirtiesOwningRegistryEvenIfCraftStillRegistered() {
        var registry = new UserSatellites();
        var craft = registry.add(UUID.randomUUID(), 100);
        craft.camera.loadPrint(savedPrint());
        assertNotNull(craft.camera.printable());
        registry.setDirty(false);
        craft.setDirty(false);
        craft.discardCamera();
        assertTrue(registry.isDirty());
        assertFalse(craft.isDirty());
        var stored = registry.save(new CompoundTag(), null);
        var record = stored.getList("craft", Tag.TAG_COMPOUND).getCompound(0);
        assertFalse(record.contains("print"));
        assertNull(Satellite.load(record, null).camera.printable());
    }

    @Test void shutdownFlushMarksBothSavedDataOwnersDirty() {
        var craft = Satellite.load(savedPrint(), null);
        craft.setDirty(false);
        craft.flushCameraPrint();
        assertTrue(craft.isDirty());
        assertEquals(savedPrint().getCompound("print"), craft.save(new CompoundTag(), null).getCompound("print"));

        var registry = new UserSatellites();
        var user = registry.add(UUID.randomUUID(), 100);
        user.camera.loadPrint(savedPrint());
        registry.setDirty(false);
        user.flushCameraPrint();
        assertTrue(registry.isDirty());
        assertEquals(savedPrint().getCompound("print"),
                registry.save(new CompoundTag(), null).getList("craft", Tag.TAG_COMPOUND).getCompound(0).getCompound("print"));
    }

    @Test void removingPlayerSatelliteDropsItsPersistedRecord() {
        var registry = new UserSatellites();
        var id = UUID.randomUUID();
        var craft = registry.add(id, 100);
        craft.camera.loadPrint(savedPrint());
        registry.setDirty(false);
        assertTrue(registry.remove(id));
        assertTrue(registry.isDirty());
        assertNull(craft.camera.printable());
        assertTrue(registry.save(new CompoundTag(), null).getList("craft", Tag.TAG_COMPOUND).isEmpty());
    }
}
