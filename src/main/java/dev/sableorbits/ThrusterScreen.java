package dev.sableorbits;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.List;
import java.util.Locale;

final class ThrusterScreen extends AbstractContainerScreen<ThrusterMenu> {
    private static final int TEXT = 0xfff4edda;
    private static final int MUTED = 0xffb1bfc3;
    private static final int BRASS = 0xffffc66e;
    private static final int CYAN = 0xff70ddeb;
    private static final int INSET = 0xff101820;
    private PowerSlider slider;

    ThrusterScreen(ThrusterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 254;
        imageHeight = 188;
    }

    private static Component label(String name) {
        return Component.translatable("thruster." + name);
    }

    @Override
    protected void init() {
        super.init();
        slider = addRenderableWidget(new PowerSlider());
        addRenderableWidget(new Control(14, 51, 20, Component.literal("−"), () -> setPower(slider.percent() - 1), -1));
        addRenderableWidget(new Control(220, 51, 20, Component.literal("+"), () -> setPower(slider.percent() + 1), -1));
        addRenderableWidget(new Control(14, 84, 110, label("center"), () -> send(ThrusterMenu.CENTER), 0));
        addRenderableWidget(new Control(130, 84, 110, label("local"), () -> send(ThrusterMenu.LOCAL), 1));
    }

    private void setPower(int percent) {
        int power = Math.clamp(percent, 0, 100);
        slider.sync(power);
        send(power);
    }

    private void send(int action) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
    }

    @Override
    protected void containerTick() {
        if (!isDragging()) slider.sync(menu.throttle.get());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        if (menu.creative.get() == 0 && isHovering(10, 125, 234, 54, mouseX, mouseY)) {
            g.renderComponentTooltip(font, List.of(label("drive_hint"), label("fuel_hint"), label("break_hint")),
                    mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (isDragging() && getFocused() == slider) return slider.mouseDragged(x, y, button, dx, dy);
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x + 2, y + 3, x + 256, y + 191, 0x75000000);
        g.fill(x, y, x + 254, y + 188, 0xff11151a);
        g.fillGradient(x + 1, y + 1, x + 253, y + 187, 0xff957451, 0xff564b40);
        g.fill(x + 3, y + 3, x + 251, y + 185, 0xff253039);
        g.fill(x + 4, y + 4, x + 250, y + 29, 0xff36434b);
        g.fill(x + 4, y + 29, x + 250, y + 30, INSET);
        g.fill(x + 10, y + 125, x + 244, y + 179, INSET);
        g.renderItem((menu.creative.get() == 1 ? Thrusters.CREATIVE : Thrusters.LAVA).get().asItem().getDefaultInstance(),
                x + 11, y + 8);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        boolean creative = menu.creative.get() != 0;
        int output = menu.output.get();
        int rpm = menu.rpm.get();
        g.drawString(font, title, 33, 12, TEXT, false);
        String status = "idle";
        if (output > 0) status = "running";
        else if (menu.throttle.get() == 0) status = "off";
        else if (!creative && menu.lava.get() == 0) status = "empty";
        right(g, label(status), 12, output > 0 ? CYAN : BRASS);
        g.drawString(font, label("power"), 15, 38, MUTED, false);
        right(g, Component.literal(slider.percent() + "%"), 38, BRASS);
        g.drawCenteredString(font, label(menu.local.get() == 1 ? "local_hint" : "center_hint"), 127, 110, MUTED);
        g.drawString(font, Component.literal(rpm + " RPM"), 17, 133, TEXT, false);
        int max = creative ? ThrusterEntity.CREATIVE_FORCE : ThrusterEntity.MAX_FORCE;
        right(g, Component.translatable("thruster.force", String.format(Locale.ROOT, "%.1f", max * output / 100.0)), 133, CYAN);
        int value = creative ? output : menu.lava.get();
        int capacity = creative ? 100 : ThrusterEntity.CAPACITY;
        g.fill(17, 148, 237, 155, 0xff323d46);
        g.fillGradient(17, 148, 17 + 220 * value / capacity, 155, creative ? CYAN : BRASS, creative ? 0xff368dbb : 0xffed5827);
        if (creative) {
            g.drawString(font, label("creative_hint"), 17, 163, MUTED, false);
        } else {
            g.drawString(font, Component.literal(value + " / " + capacity + " mB"), 17, 163, BRASS, false);
            right(g, Component.literal(String.format(Locale.ROOT, "%.1f mB/s", output / 5.0)), 163, MUTED);
        }
    }

    private void right(GuiGraphics g, Component text, int y, int color) {
        g.drawString(font, text, 237 - font.width(text), y, color, false);
    }

    private final class Control extends Button {
        private final int mode;

        Control(int x, int y, int width, Component text, Runnable action, int mode) {
            super(leftPos + x, topPos + y, width, 20, text, button -> action.run(), DEFAULT_NARRATION);
            this.mode = mode;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean selected = mode == menu.local.get();
            int x = getX(), y = getY();
            g.fill(x, y, x + width, y + height, isHoveredOrFocused() ? TEXT : selected ? CYAN : 0xff68777e);
            g.fill(x + 1, y + 1, x + width - 1, y + height - 1, selected ? 0xff21535d : 0xff35424b);
            g.drawCenteredString(font, getMessage(), x + width / 2, y + 6, selected ? CYAN : TEXT);
        }
    }

    private final class PowerSlider extends AbstractSliderButton {
        PowerSlider() {
            super(leftPos + 40, topPos + 51, 174, 20, label("power"), menu.throttle.get() / 100.0);
        }

        int percent() { return (int) Math.round(value * 100); }

        void sync(int percent) {
            value = percent / 100.0;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(label("power").getString() + " " + percent() + "%"));
        }

        @Override
        protected void applyValue() {
            send(percent());
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int x = getX() + 4, y = getY();
            int end = x + width - 8;
            int thumb = x + (int) Math.round(value * (end - x));
            g.fill(x, y + 7, end, y + 13, INSET);
            g.fill(x, y + 8, thumb, y + 12, BRASS);
            for (int i = 0; i <= 10; i++) {
                int mark = x + i * (end - x) / 10;
                g.fill(mark, y + 15, mark + 1, y + 18, 0xff819096);
            }
            g.fill(thumb - 4, y + 2, thumb + 4, y + 18, isHoveredOrFocused() ? TEXT : BRASS);
            g.fill(thumb - 1, y + 6, thumb + 1, y + 14, INSET);
        }
    }
}
