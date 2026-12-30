package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PhotoPixelsTest {
    private static byte[] expected(BufferedImage image, int x, int y, int w, int h) {
        byte[] out = new byte[w * h * 3];
        int p = 0;
        for (int yy = y; yy < y + h; yy++) for (int xx = x; xx < x + w; xx++) {
            int rgb = image.getRGB(xx, yy);
            out[p++] = (byte) (rgb >> 16);
            out[p++] = (byte) (rgb >> 8);
            out[p++] = (byte) rgb;
        }
        return out;
    }

    @Test void standardPngAndRandomAccessAgreeAtEveryResetAndFinalPartialGroup() throws Exception {
        int w = 6144, h = 145;
        byte[] bytes;
        int[] index;
        try (var png = new PngWriter(w,h)) {
            var random = new Random(261230L);
            var row = new int[w];
            for (int y = 0; y < h; y++) {
                // Both highly compressible and incompressible data exercise short and full IDAT buffers.
                for (int x = 0; x < w; x++) row[x] = y % 4 == 0 ? x % 13 : random.nextInt(0x1000000);
                png.writeRow(row, 0);
            }
            bytes = png.finish();
            index = png.rowOffsets();
        }
        assertEquals((h + 15) / 16, index.length);
        for (int i = 1; i < index.length; i++) assertTrue(index[i] > index[i - 1]);
        var image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertEquals(w, image.getWidth());
        assertEquals(h, image.getHeight());
        int[][] regions = {{0,0,4096,1}, {6143,0,1,64}, {6100,15,32,64}, {100,16,64,64},
                {0,31,4096,1}, {6143,144,1,1}, {6100,128,44,17}};
        for (var r : regions) assertArrayEquals(expected(image,r[0],r[1],r[2],r[3]),
                PngPixels.read(bytes,index,w,h,r[0],r[1],r[2],r[3]), java.util.Arrays.toString(r));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,-1,0,1,1));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,6143,0,2,1));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,0,0,1,65));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,0,0,4097,1));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,0,0,Integer.MAX_VALUE,Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> PngPixels.read(bytes,index,w,h,0,h,1,1));
    }

    @Test void regionIsFinalRenderedRgbForAllBands() throws Exception {
        var scene = List.of(new CameraFrame.Cube(new Vector3d(0,0,-5),new Quaterniond(),new Vector3d(2),-1,0xe26918,false),
                new CameraFrame.Cube(new Vector3d(0,0,-3),new Quaterniond(),new Vector3d(0.75),-1,0x66b9ee,false,0.4f));
        for (var band : CameraFrame.Band.values()) {
            var frame = new CameraFrame(band,80,65,60,new Vector3d(),new Quaterniond(),new Vector3d(5,5,0));
            var photo = frame.render(scene);
            var decoded = ImageIO.read(new ByteArrayInputStream(photo.png()));
            var pixels = PngPixels.read(photo.png(),photo.rowOffsets(),80,65,8,1,64,64);
            assertArrayEquals(expected(decoded,8,1,64,64), pixels);
        }
    }

    @Test void albumStatusUsesFrozenPoseAndRawReadsOnlyAfterReady() throws Exception {
        Vector3d eye = new Vector3d(10,20,30);
        Quaterniond orientation = new Quaterniond().rotateY(Math.PI/2);
        var queue = new CameraQueue();
        try (queue) {
            var frame = new CameraFrame(CameraFrame.Band.DEPTH,32,32,30,eye,orientation,new Vector3d());
            // Changes to the live objects cannot change the exposure's own position or basis.
            eye.zero(); orientation.identity();
            var album = new CameraQueue.Album();
            var gate = new CountDownLatch(1);
            queue.submit(album,1,201,frame,1024, () -> {
                assertTrue(gate.await(5,TimeUnit.SECONDS));
                return frame.render(List.of());
            });
            var before = queue.status(album,1);
            assertEquals(201L,before.get("tick"));
            assertEquals(30.0,before.get("horizontalFov"));
            assertEquals(Map.of("x",10.0,"y",20.0,"z",30.0),before.get("eye"));
            @SuppressWarnings("unchecked") var forward = (Map<String,Double>) before.get("forward");
            @SuppressWarnings("unchecked") var up = (Map<String,Double>) before.get("up");
            @SuppressWarnings("unchecked") var right = (Map<String,Double>) before.get("right");
            assertEquals(-1,forward.get("x"),1e-12);
            assertEquals(1,up.get("y"),1e-12);
            assertEquals(-1,right.get("z"),1e-12);
            assertThrows(IllegalArgumentException.class, () -> queue.readPixels(album,1,0,0,1,1));
            gate.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while(!queue.status(album,1).get("stage").equals("ready")) {
                assertTrue(System.nanoTime() < deadline);
                Thread.sleep(1);
            }
            assertArrayEquals(new byte[32*32*3],queue.readPixels(album,1,0,0,32,32));
            assertEquals(before.get("eye"),queue.status(album,1).get("eye"));
            assertEquals(before.get("forward"),queue.status(album,1).get("forward"));
            assertThrows(IllegalArgumentException.class, () -> queue.readPixels(new CameraQueue.Album(),1,0,0,1,1));
        }
    }

    @Test void optionalCenteredGuardFollowsExactHorizontalAndVerticalProjection() {
        var frame = new CameraFrame(CameraFrame.Band.OPTICAL,200,100,90,new Vector3d(3,0,0),new Quaterniond(),new Vector3d());
        assertTrue(frame.centered(new Vector3d(3,0,-100)));
        assertTrue(frame.centered(new Vector3d(12,4,-100)));
        assertFalse(frame.centered(new Vector3d(14,0,-100)));
        assertFalse(frame.centered(new Vector3d(3,6,-100)));
        assertFalse(frame.centered(new Vector3d(3,0,100)));
        assertFalse(frame.centered(new Vector3d(3,0,0)));
    }
}
