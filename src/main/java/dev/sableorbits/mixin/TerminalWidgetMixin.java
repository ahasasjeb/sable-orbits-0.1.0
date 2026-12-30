package dev.sableorbits.mixin;

import dan200.computercraft.client.render.text.FixedWidthFontRenderer;
import dan200.computercraft.core.terminal.Terminal;
import dan200.computercraft.core.terminal.TextBuffer;
import dan200.computercraft.core.util.Colour;
import dev.sableorbits.compat.cc.client.LegacyChineseText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.IntUnaryOperator;

/** Best-effort text overlay for the stock byte terminal. Unicode Support owns the entire GUI when installed. */
@Pseudo
@Mixin(targets = "dan200.computercraft.client.gui.widgets.TerminalWidget", remap = false)
abstract class TerminalWidgetMixin {
    @Shadow @Final private Terminal terminal;
    @Shadow @Final private int innerX;
    @Shadow @Final private int innerY;

    @Inject(method = "renderWidget", at = @At("TAIL"), require = 0)
    private void drawChinese(GuiGraphics gui, int mouseX, int mouseY, float partial, CallbackInfo ci) {
        if (!LegacyChineseText.enabled(ModList.get()::isLoaded)) return;
        var font = Minecraft.getInstance().font;
        int w = FixedWidthFontRenderer.FONT_WIDTH;
        int h = FixedWidthFontRenderer.FONT_HEIGHT;
        for (int row = 0; row < terminal.getHeight(); row++) {
            var text = terminal.getLine(row);
            IntUnaryOperator cells = text::charAt;
            int first = LegacyChineseText.start(text.length(), cells);
            if (first < 0) continue;
            var foreground = terminal.getTextColourLine(row);
            var background = terminal.getBackgroundColourLine(row);
            int end = LegacyChineseText.end(first, text.length(), cells, foreground::charAt, background::charAt);
            if (end < 0) continue;

            int y = innerY + row * h;
            int cursor = terminal.getCursorX();
            boolean cursorOnRow = terminal.getCursorBlink() && terminal.getCursorY() == row;
            gui.pose().pushPose();
            // CC offsets its native text slightly above the terminal background.
            // Place our replacement in front of both, without affecting later widgets.
            gui.pose().translate(0, 0, 1);
            try {
                for (int col = first; col < end; col++) {
                    char glyph = LegacyChineseText.chinese(cells, col, end);
                    if (glyph == 0) continue;
                    if (!cursorOnRow || cursor < col || cursor >= col + 3) {
                        // A stock CC terminal still uses one cell per byte. Replace
                        // only these three cells, without shifting adjacent text or the cursor.
                        int x = innerX + col * w;
                        String letter = String.valueOf(glyph);
                        gui.fill(x, y, x + 3 * w, y + h, color(background, col, Colour.BLACK));
                        gui.drawString(font, letter, x + (3 * w - font.width(letter)) / 2,
                                y, color(foreground, col, Colour.WHITE), false);
                    }
                    col += 2;
                }
            } finally {
                gui.pose().popPose();
            }
        }
    }

    private int color(TextBuffer line, int col, Colour fallback) {
        return terminal.getPalette().getRenderColours(FixedWidthFontRenderer.getColour(line.charAt(col), fallback));
    }
}
