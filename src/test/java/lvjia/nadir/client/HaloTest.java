package lvjia.nadir.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HaloTest {
    @Test
    void cachedVerticesAndColorsAreBitIdenticalToOriginal() {
        for (boolean star : new boolean[]{false, true}) {
            int color = star ? 0xff983b : 0x60cfff;
            for (int band = 0; band <= 8; band++) {
                int tint = band == 0 ? color | (star ? 0xd0000000 : 0x90000000)
                        : color | (int) ((star ? 208 : 144) * Math.pow(1 - band / 8.0, 3)) << 24;
                assertEquals(tint, SpaceRenderer.Halo.tint(star, band));
                for (int side : new int[]{1, 13, 20, 60, 127}) {
                    float half = side * 0.5f;
                    float radius = half * (1 + band * (star ? 0.36f : 0.1f));
                    for (int segment = 0; segment <= 48; segment++) {
                        double angle = segment * Math.TAU / 48;
                        assertEquals(Float.floatToRawIntBits((float) Math.cos(angle) * radius),
                                Float.floatToRawIntBits(SpaceRenderer.Halo.x(segment, radius)));
                        assertEquals(Float.floatToRawIntBits((float) Math.sin(angle) * radius),
                                Float.floatToRawIntBits(SpaceRenderer.Halo.y(segment, radius)));
                    }
                }
            }
        }
    }
}
