package dev.sableorbits.compat.cc.client;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class LegacyChineseTextTest {
    private static String bytes(String text) {
        return new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    private static int start(String text) {
        return LegacyChineseText.start(text.length(), text::charAt);
    }

    private static int end(String text, IntUnaryOperator fg, IntUnaryOperator bg) {
        return LegacyChineseText.end(start(text), text.length(), text::charAt, fg, bg);
    }

    private static int end(String text) {
        return end(text, i -> '0', i -> 'f');
    }

    @Test
    void unicodeAddonOwnsTheTerminalWheneverInstalled() {
        List<String> requested = new ArrayList<>();
        assertTrue(LegacyChineseText.enabled(id -> { requested.add(id); return false; }));
        assertFalse(LegacyChineseText.enabled(id -> { requested.add(id); return true; }));
        assertEquals(List.of("cc_tweaked_unicode_support", "cc_tweaked_unicode_support"), requested);
    }

    @Test
    void chinesePunctuationAndIdeographsUseOriginalBytePositions() {
        String text = bytes("ID\t你好，B。   ");
        int start = start(text), end = end(text);
        assertEquals(3, start);
        assertEquals(16, end);
        List<Integer> positions = new ArrayList<>();
        StringBuilder decoded = new StringBuilder();
        for (int col = start; col < end; col++) {
            char ch = LegacyChineseText.chinese(text::charAt, col, end);
            if (ch == 0) continue;
            positions.add(col);
            decoded.append(ch);
            col += 2;
        }
        assertEquals(List.of(3, 6, 9, 13), positions);
        assertEquals("你好，。", decoded.toString());
        assertEquals('B', text.charAt(12));
        String punctuation = bytes("“【……】”");
        assertEquals(0, start(punctuation));
        assertEquals(punctuation.length(), end(punctuation));
    }

    @Test
    void ordinaryAsciiAndActualUnicodeCellsAreNeverReinterpreted() {
        assertEquals(-1, start(""));
        assertEquals(-1, start("ASCII\ttext  "));
        assertEquals(-1, start("真实Unicode"));
        assertEquals(-1, start("ä\u00b8")); // incomplete as three-byte UTF-8
    }

    @Test
    void rejectGraphicsAndDamagedByteSequencesAnywhereInTheRow() {
        String han = bytes("中");
        assertEquals(-1, start("\u0081" + han));
        assertEquals(-1, start(han.substring(0, 2)));
        assertEquals(-1, end(han + "\u0081"));
        assertEquals(-1, end(han + bytes("🙂")));
        assertEquals(-1, end(han + "\u00e4 A"));
        assertEquals(-1, end(han + "\u00e4\u00b8\u0180"));
    }

    @Test
    void preserveStyleBoundariesButRejectAnOverwrittenCharacter() {
        String text = bytes("中A文");
        // Distinct full glyphs, the ASCII separator and trailing cells can all
        // have different colours. Every replacement is limited to its own cells.
        assertEquals(text.length(), end(text,
                i -> i < 3 ? '0' : i == 3 ? 'c' : 'e',
                i -> i < 3 ? 'f' : i == 3 ? 'd' : 'a'));
        assertEquals(-1, end(text, i -> i == 1 ? 'c' : '0', i -> 'f'));
        assertEquals(-1, end(text, i -> '0', i -> i == 6 ? 'd' : 'f'));
    }
}
