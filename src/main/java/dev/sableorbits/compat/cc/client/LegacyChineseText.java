package dev.sableorbits.compat.cc.client;

import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/**
 * A best-effort display fallback for unmodified CC byte terminals.
 * This does not alter terminal storage, cursor positions, or Lua string semantics.
 */
public final class LegacyChineseText {
    private static final String UNICODE_SUPPORT = "cc_tweaked_unicode_support";

    private LegacyChineseText() {}

    public static boolean enabled(Predicate<String> isModLoaded) {
        return !isModLoaded.test(UNICODE_SUPPORT);
    }

    /**
     * Skip ordinary ASCII rows without touching their colours. If the first
     * non-ASCII byte is not Chinese text, leave the entire row to CC.
     */
    public static int start(int length, IntUnaryOperator text) {
        int col = 0;
        while (col < length && ascii(text.applyAsInt(col))) col++;
        return col < length && chinese(text, col, length) != 0 ? col : -1;
    }

    /**
     * Only overlay plain text rows. Preserve native CC graphics and partially
     * overwritten UTF-8 sequences rather than guessing how they should look.
     */
    public static int end(int start, int length, IntUnaryOperator text,
                          IntUnaryOperator foreground, IntUnaryOperator background) {
        if (start < 0 || start >= length) return -1;
        int end = length;
        while (end > start && text.applyAsInt(end - 1) == ' ') end--;

        for (int col = start; col < end;) {
            if (ascii(text.applyAsInt(col))) {
                col++;
                continue;
            }
            if (chinese(text, col, end) == 0) return -1;
            int fg = foreground.applyAsInt(col), bg = background.applyAsInt(col);
            for (int i = 1; i < 3; i++) {
                if (background.applyAsInt(col + i) != bg || foreground.applyAsInt(col + i) != fg) return -1;
            }
            col += 3;
        }
        return end;
    }

    private static boolean ascii(int cell) {
        return cell == '\t' || cell >= ' ' && cell <= '~';
    }

    /** A narrow UTF-8 decoder for Chinese ideographs and punctuation, not arbitrary CC bytes. */
    public static char chinese(IntUnaryOperator text, int col, int end) {
        if (col + 2 >= end) return 0;
        int first = text.applyAsInt(col);
        if (first < 0xe0 || first > 0xef) return 0;
        int second = text.applyAsInt(col + 1), third = text.applyAsInt(col + 2);
        if (second < 0x80 || second > 0xbf || third < 0x80 || third > 0xbf) return 0;
        char glyph = (char) ((first & 15) << 12 | (second & 63) << 6 | third & 63);
        return (glyph >= 0x3400 && glyph <= 0x4dbf
                || glyph >= 0x4e00 && glyph <= 0x9fff
                || glyph >= 0xf900 && glyph <= 0xfaff
                || glyph >= 0x3000 && glyph <= 0x303f
                || glyph >= 0xff01 && glyph <= 0xff60
                || glyph == '—' || glyph == '…' || glyph == '‘' || glyph == '’'
                || glyph == '“' || glyph == '”' || glyph == '￥') ? glyph : 0;
    }
}
