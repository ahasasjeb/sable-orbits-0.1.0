package dev.sableorbits.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

public abstract class MachineScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M> {
    protected static final int TEXT = 0xff404040;
    private static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("container/slot");

    public MachineScreen(M menu, Inventory inventory, Component title, int height) {
        super(menu, inventory, title);
        imageWidth = 222;
        imageHeight = height;
    }

    protected abstract ItemStack icon();
    protected abstract String deviceId();

    protected Button button(int x, int y, int w, Component message, Runnable action) {
        return addRenderableWidget(Button.builder(message, button -> action.run())
                .bounds(leftPos + x, topPos + y, w, 20).build());
    }

    protected void send(int action) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
    }

    protected void right(GuiGraphics g, Component text, int y, int color) {
        g.drawString(font, text, imageWidth - 10 - font.width(text), y, color, false);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        // Vanilla container border, matching the satellite console.
        g.fill(x + 2, y, x + w - 2, y + h, 0xff000000);
        g.fill(x, y + 2, x + w, y + h - 2, 0xff000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xff555555);
        g.fill(x + 1, y + 1, x + w - 3, y + h - 3, 0xffffffff);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xffc6c6c6);
        g.blitSprite(SLOT, x + 10, y + 8, 18, 18);
        g.renderItem(icon(), x + 11, y + 9);
        g.fill(x + 10, y + 30, x + w - 10, y + 31, 0xff8b8b8b);
        g.fill(x + 10, y + 31, x + w - 10, y + 32, 0xffffffff);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 33, 13, TEXT, false);
        right(g, Component.literal("ID " + deviceId()), 13, TEXT);
    }
}
