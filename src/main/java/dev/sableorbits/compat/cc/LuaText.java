package dev.sableorbits.compat.cc;

import java.nio.charset.StandardCharsets;

/** Encoding boundary for human-readable Java text sent to ComputerCraft's Lua VM. */
public final class LuaText {
    private LuaText() {}

    /**
     * CC/Cobalt converts a Java String into one Lua byte per Java character, replacing
     * characters above 255 with '?'. Carry UTF-8 bytes in those character slots instead.
     * Use this for authored text returned as a Java String or passed to LuaException,
     * never on strings already received from Lua or on arbitrary protocol/binary data.
     */
    public static String encode(String text) {
        return new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }
}
