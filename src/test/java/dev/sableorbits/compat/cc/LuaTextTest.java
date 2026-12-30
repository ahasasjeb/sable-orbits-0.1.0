package dev.sableorbits.compat.cc;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.ValueFactory;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

final class LuaTextTest {
    private static byte[] bytes(LuaString text) {
        var buffer = text.toBuffer();
        var bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    @Test void authoredTextSurvivesCobaltsJavaStringReturnPath() {
        String text = "轨道 attitude：中文 é 示例𠀀";
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), bytes(ValueFactory.valueOf(LuaText.encode(text))));
    }

    @Test void utf8ErrorSurvivesCobaltsLuaErrorStringConstructor() {
        String message = "俯仰角范围 -180 到 180，倾角范围 -90 到 90";
        var error = new LuaError(LuaText.encode(message), 1);
        assertArrayEquals(message.getBytes(StandardCharsets.UTF_8), bytes((LuaString) error.getValue()));
    }

    @Test void asciiTextRemainsIdentical() {
        String text = "Unknown target. Use earth or a UUID.";
        assertEquals(text, LuaText.encode(text));
        assertArrayEquals(text.getBytes(StandardCharsets.US_ASCII), bytes(ValueFactory.valueOf(LuaText.encode(text))));
    }
}
