package dev.sableorbits.imaging.device;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.sableorbits.imaging.CameraFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/** Run last: real block entity NBT copying, camera shutter, and Sable's own assembly callbacks. */
public final class CameraDeviceTest {
    public static void run(GameTestHelper h) {
        var level = h.getLevel(); // ordinary terrain, never create any additional Space plot or loading ticket
        var at = h.absolutePos(new BlockPos(3, 9, 3));
        var support = at.south();
        var copyAt = at.east(2);
        level.setBlockAndUpdate(at, CameraDevices.CAMERA.get().defaultBlockState());
        level.setBlockAndUpdate(support, Blocks.IRON_BLOCK.defaultBlockState());
        var source = (CameraEntity) level.getBlockEntity(at);
        h.assertTrue(source != null, "Camera block entity missing");
        String identity = source.id();
        var album = source.camera();
        long tick = level.getGameTime();
        int first = source.capture(CameraFrame.Band.OPTICAL, 64, 32, 60, 0, 0, 0);
        h.assertTrue(album.status(first).get("tick").equals(tick), "Camera shutter changed its tick");

        // Real BE NBT used by structure/clone tools, not a new, empty item placement.
        var nbt = source.saveWithFullMetadata(level.registryAccess());
        level.setBlockAndUpdate(copyAt, CameraDevices.CAMERA.get().defaultBlockState());
        var copy = (CameraEntity) level.getBlockEntity(copyAt);
        h.assertTrue(copy != null, "Copied camera block entity missing");
        copy.loadWithComponents(nbt, level.registryAccess());
        h.assertTrue(!copy.id().equals(identity) && copy.camera() != album, "Copied camera stole original identity");
        h.assertTrue(copy.camera().printable() == null, "Copied camera stole original photograph");
        level.removeBlock(copyAt, false);

        h.runAfterDelay(80, () -> {
            h.assertTrue("ready".equals(album.status(first).get("stage")), "Ordinary camera did not render");
            h.assertTrue(album.read(first, 1).length > 8, "Ordinary camera returned no PNG");
            h.assertTrue(album.printable() != null, "Ordinary camera returned no print");
            long nextTick = level.getGameTime();
            int second = source.capture(CameraFrame.Band.DEPTH, 1024, 576, 90, 0, 0, 0);
            h.assertTrue(second != first, "Repeated shutter reused exposure number");

            var container = SubLevelContainer.getContainer(level);
            h.assertTrue(container != null, "Missing Sable container in ordinary world");
            var body = SubLevelAssemblyHelper.assembleBlocks(level, at, List.of(at, support),
                    new BoundingBox3i(at.getX(), at.getY(), at.getZ(), support.getX(), support.getY(), support.getZ()));
            try {
                h.assertTrue(level.isEmptyBlock(at), "Sable assembly did not clear source camera");
                CameraEntity mounted = null;
                for (var holder : body.getPlot().getLoadedChunks())
                    for (var entity : holder.getChunk().getBlockEntities().values())
                        if (entity instanceof CameraEntity camera) mounted = camera;
                h.assertTrue(mounted != null, "Sable assembly lost camera");
                h.assertTrue(identity.equals(mounted.id()) && mounted.camera() == album, "Sable assembly replaced camera identity or album");
                h.assertTrue(album.status(second).get("tick").equals(nextTick), "Moved camera retimed existing exposure");
                h.assertTrue(album.read(first, 1).length > 8 && album.printable() != null, "Sable assembly lost completed photo");
                h.assertTrue(!container.collectForceLoadedSubLevels().contains(body), "Camera pinned ordinary spacecraft");
                boolean stale = false;
                try { source.id(); } catch (IllegalArgumentException expected) { stale = true; }
                h.assertTrue(stale, "Detached old camera still accessible");
            } finally {
                container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
            }
            h.assertTrue(album.printable() == null && !album.pending(second), "Permanently deleted plot retained camera album");
            System.out.println("CAMERA_DEVICE real NBT clone + shutter + Sable move + removal + no pin passed");
            h.succeed();
        });
    }

    private CameraDeviceTest() {}
}
