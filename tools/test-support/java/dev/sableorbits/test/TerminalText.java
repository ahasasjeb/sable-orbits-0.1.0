package dev.sableorbits.test;

import dan200.computercraft.core.terminal.Terminal;

import java.nio.charset.StandardCharsets;

/** CC stores one byte per cell. Decode the UTF-8 written by the bundled Lua programs. */
public final class TerminalText {
    private TerminalText() {}

    public static String line(Terminal terminal, int row) {
        var bytes = terminal.getLine(row).toString().getBytes(StandardCharsets.ISO_8859_1);
        return new String(bytes, StandardCharsets.UTF_8).strip();
    }
}
