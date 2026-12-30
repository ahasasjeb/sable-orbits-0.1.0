package dev.sableorbits.imaging;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;

public final class PhotoPrintTest {
    public static void run(GameTestHelper h) {
        var image = new CompoundTag();
        image.putInt("id", 51);
        image.putString("band", "infrared");
        image.putLong("tick", 100);
        image.putByteArray("pixels", new byte[CameraFrame.PRINT_BYTES]);
        var saved = new CompoundTag();
        saved.put("print", image);
        var camera = new SatelliteCamera();
        camera.loadPrint(saved);
        h.assertTrue(image.equals(camera.printable()), "Saved print lost");
        try {
            camera.read(51, 1);
            h.fail("Print preview unexpectedly restored a PNG");
        } catch (IllegalArgumentException expected) {
            // Only the wall print is persisted.
        }

        image.putByteArray("pixels", new byte[CameraFrame.PRINT_BYTES - 1]);
        camera.loadPrint(saved);
        h.assertTrue(camera.printable() == null, "Truncated print accepted");
        image.putByteArray("pixels", new byte[CameraFrame.PRINT_BYTES]);
        image.putString("band", "unknown");
        h.assertTrue(!SatelliteCamera.validPrint(image), "Unsupported print band accepted");

        var first = new PhotoPrint.Pixels(new byte[]{0, 31});
        var copy = new PhotoPrint.Pixels(new byte[]{0, 31});
        var different = new PhotoPrint.Pixels(new byte[]{1, 0});
        h.assertTrue(first.equals(copy), "Copied photos cannot share a texture");
        h.assertTrue(first.hashCode() == different.hashCode() && !first.equals(different),
                "Texture cache confuses different pictures with the same hash");
        System.out.println("PHOTO_PRINT persistence + validation + cache keys passed");
    }
}
