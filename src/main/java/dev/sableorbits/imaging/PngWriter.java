package dev.sableorbits.imaging;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/** Non-interlaced RGB PNG. A single zlib stream spans all IDAT chunks. */
final class PngWriter implements AutoCloseable {
    private final ByteArrayOutputStream png = new ByteArrayOutputStream();
    private final DataOutputStream out = new DataOutputStream(png);
    private final CRC32 crc = new CRC32();
    private static final byte[] IDAT = "IDAT".getBytes(StandardCharsets.US_ASCII);
    private final Deflater encoder;
    // Each group starts at a fresh deflate block. PNG remains a single standard zlib stream.
    // The offsets permit bounded random access to exact composite RGB without a second image.
    static final int ROW_GROUP = 16;
    private final int height;
    private final int[] rowOffsets;
    private int remaining;
    private final byte[] block = new byte[32768];
    private final byte[] row;

    PngWriter(int width, int height) throws IOException {
        if (width < 1 || height < 1 || width > (Integer.MAX_VALUE - 1) / 3)
            throw new IllegalArgumentException("Invalid PNG dimensions");
        this.height = remaining = height;
        rowOffsets = new int[(height + ROW_GROUP - 1) / ROW_GROUP];
        row = new byte[1 + width * 3]; // zero filter byte, then red, green, blue
        out.writeLong(0x89504e470d0a1a0aL);
        byte[] header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 2).array();
        chunk("IHDR".getBytes(StandardCharsets.US_ASCII), header, header.length);
        encoder = new Deflater(Deflater.BEST_SPEED);
        rowOffsets[0] = png.size();
    }

    void writeRow(int[] colors, int start) throws IOException {
        if (remaining <= 0) throw new IllegalStateException("Too many PNG rows");
        for (int i = 1; i < row.length; i += 3) {
            int color = colors[start++];
            row[i] = (byte) (color >> 16);
            row[i + 1] = (byte) (color >> 8);
            row[i + 2] = (byte) color;
        }
        remaining--;
        encoder.setInput(row);
        while (!encoder.needsInput()) drain();
        int written = height - remaining;
        if (remaining != 0 && written % ROW_GROUP == 0) {
            // Flush until all block data and the dictionary-reset marker have been emitted.
            int length;
            do {
                length = encoder.deflate(block, 0, block.length, Deflater.FULL_FLUSH);
                if (length > 0) chunk(IDAT, block, length);
            } while (length == block.length);
            rowOffsets[written / ROW_GROUP] = png.size();
        }
    }

    private void drain() throws IOException {
        int length = encoder.deflate(block);
        if (length > 0) chunk(IDAT, block, length);
    }

    private void chunk(byte[] type, byte[] data, int length) throws IOException {
        out.writeInt(length);
        out.write(type);
        out.write(data, 0, length);
        crc.reset();
        crc.update(type);
        crc.update(data, 0, length);
        out.writeInt((int) crc.getValue());
    }

    byte[] finish() throws IOException {
        if (remaining != 0) throw new IllegalStateException("Incomplete or finalized PNG");
        remaining = -1;
        encoder.finish();
        while (!encoder.finished()) drain();
        chunk("IEND".getBytes(StandardCharsets.US_ASCII), block, 0);
        return png.toByteArray();
    }

    int[] rowOffsets() {
        if (remaining != -1) throw new IllegalStateException("Incomplete PNG");
        return rowOffsets.clone();
    }

    @Override public void close() {
        encoder.end();
    }
}
