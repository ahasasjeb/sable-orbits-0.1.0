package dev.sableorbits.imaging;

import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Reads the renderer's RGB8/filter-0 PNG at an indexed deflate reset point. */
final class PngPixels {
    // One Lua binary message and at most 79 input scanlines (1.39 MiB even at 6144 px).
    static final int MAX_PIXELS = CameraQueue.CHUNK / 3;
    static final int MAX_ROWS = 64;

    static byte[] read(byte[] png, int[] rowOffsets, int width, int height,
                       int x, int y, int w, int h) {
        if (w <= 0 || h <= 0 || x < 0 || y < 0 || w > width - x || h > height - y
                || h > MAX_ROWS || (long) w * h > MAX_PIXELS)
            throw new IllegalArgumentException("Expected an in-bounds pixel region of at most 4096 pixels and 64 rows");
        int group = y / PngWriter.ROW_GROUP;
        if (group >= rowOffsets.length) throw new IllegalArgumentException("Pixel index unavailable");
        int firstRow = group * PngWriter.ROW_GROUP;
        int next = rowOffsets[group];
        byte[] row = new byte[1 + width * 3];
        byte[] output = new byte[w * h * 3];
        // The first group begins with the zlib header. Later groups begin just after
        // FULL_FLUSH markers, so their raw deflate blocks need no earlier dictionary.
        var inflate = new Inflater(group != 0);
        try {
            for (int i = firstRow; i < y + h; i++) {
                int count = 0;
                while (count < row.length) {
                    if (inflate.needsInput()) {
                        if (next < 0 || next > png.length - 12) throw new DataFormatException();
                        int length = intAt(png, next);
                        if (length <= 0 || length > png.length - next - 12 || intAt(png, next + 4) != 0x49444154)
                            throw new DataFormatException();
                        inflate.setInput(png, next + 8, length);
                        next += length + 12;
                    }
                    int n = inflate.inflate(row, count, row.length - count);
                    count += n;
                    if (n == 0 && !inflate.needsInput()) throw new DataFormatException();
                }
                if (row[0] != 0) throw new DataFormatException();
                if (i >= y) System.arraycopy(row, 1 + 3 * x, output, (i - y) * w * 3, w * 3);
            }
            return output;
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Camera pixel data is invalid");
        } finally { inflate.end(); }
    }

    private static int intAt(byte[] data, int i) {
        return (data[i] & 255) << 24 | (data[i + 1] & 255) << 16 | (data[i + 2] & 255) << 8 | data[i + 3] & 255;
    }

    private PngPixels() {}
}
