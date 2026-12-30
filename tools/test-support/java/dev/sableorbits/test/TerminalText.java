package dev.sableorbits.test;

import dan200.computercraft.core.terminal.Terminal;
import net.neoforged.fml.ModList;

import java.nio.charset.StandardCharsets;

/** Decode bundled Lua text with either vanilla CC byte cells or the optional Unicode terminal. */
public final class TerminalText {
    private TerminalText() {}

    public static String line(Terminal terminal, int row) {
        String text = terminal.getLine(row).toString();
        if (ModList.get().isLoaded("cc_tweaked_unicode_support")) return text.strip();
        return new String(text.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8).strip();
    }
}
