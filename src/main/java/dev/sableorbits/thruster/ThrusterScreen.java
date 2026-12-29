package dev.sableorbits.thruster;

import dev.sableorbits.client.MachineScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

final class ThrusterScreen extends MachineScreen<ThrusterMenu> {
    private PowerSlider slider;
    private Button centered, local, advanced;

    ThrusterScreen(ThrusterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 181);
    }

    private static Component label(String name) {
        return Component.translatable("thruster." + name);
    }

    @Override protected ItemStack icon() {
        return (menu.creative.get() == 1 ? Thrusters.CREATIVE : Thrusters.LAVA).get().asItem().getDefaultInstance();
    }

    @Override protected String deviceId() {
        return EngineNames.id(menu.high.get() << 16 | menu.low.get() & 65535);
    }

    @Override
    protected void init() {
        super.init();
        slider = addRenderableWidget(new PowerSlider());
        button(10, 52, 20, Component.literal("−"), () -> step(-1));
        button(192, 52, 20, Component.literal("+"), () -> step(1));
        centered = button(10, 76, 99, label("center"), () -> send(ThrusterMenu.CENTER));
        centered.setTooltip(Tooltip.create(label("center_hint")));
        local = button(113, 76, 99, label("local"), () -> send(ThrusterMenu.LOCAL));
        local.setTooltip(Tooltip.create(label("local_hint")));
        advanced = button(10, 151, 202, label("manual"), () -> send(ThrusterMenu.ADVANCED));
        advanced.setTooltip(Tooltip.create(label("switch_hint")));
        containerTick();
    }

    private void step(int direction) {
        int power = Math.clamp(slider.percent() + direction, 0, 100);
        slider.sync(power);
        send(power);
    }

    @Override
    protected void containerTick() {
        centered.active = menu.local.get() != 0;
        local.active = !centered.active;
        advanced.setMessage(label(menu.advanced.get() == 1 ? "advanced" : "manual"));
        if (!isDragging()) slider.sync(menu.throttle.get());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        if (isHovering(10, 100, 202, 47, mouseX, mouseY)) {
            var tips = menu.creative.get() == 1 ? List.of(label("creative_hint"))
                    : List.of(label("drive_hint"), label("fuel_hint"), label("break_hint"));
            g.renderComponentTooltip(font, tips, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (isDragging() && getFocused() == slider) return slider.mouseDragged(x, y, button, dx, dy);
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        boolean creative = menu.creative.get() == 1;
        int output = menu.output.get();
        String status = "idle";
        if (output > 0) status = "running";
        else if (menu.throttle.get() == 0) status = "off";
        else if (!creative && menu.lava.get() == 0) status = "empty";
        g.drawString(font, label(status), 10, 38, output > 0 ? 0xff20561e : TEXT, false);
        right(g, Component.literal(menu.rpm.get() + " RPM"), 38, TEXT);
        int max = creative ? ThrusterEntity.CREATIVE_FORCE : ThrusterEntity.MAX_FORCE;
        var force = Component.translatable("thruster.force", String.format(Locale.ROOT, "%.1f", max * output / 100.0));
        g.drawString(font, force, 10, 104, TEXT, false);
        right(g, Component.translatable("thruster.output", output), 104, TEXT);

        int value = creative ? output : menu.lava.get();
        int capacity = creative ? 100 : ThrusterEntity.CAPACITY;
        g.fill(10, 117, 212, 129, 0xffffffff);
        g.fill(10, 117, 211, 128, 0xff373737);
        g.fill(11, 118, 211, 128, 0xff555555);
        if (value > 0) {
            int end = 11 + Math.max(1, 200 * value / capacity);
            g.fill(11, 118, end, 128, creative ? 0xff3699bf : 0xffdb5815);
            g.fill(11, 119, end, 122, creative ? 0xff89e2ff : 0xffffaf24);
        }
        if (creative) {
            g.drawString(font, label("creative_hint"), 10, 134, TEXT, false);
        } else {
            g.drawString(font, Component.literal(value + " / " + capacity + " mB"), 10, 134, TEXT, false);
            right(g, Component.literal(String.format(Locale.ROOT, "%.1f mB/s", output / 5.0)), 134, TEXT);
        }
    }

    private final class PowerSlider extends AbstractSliderButton {
        private int lastPercent = -1;

        PowerSlider() {
            super(leftPos + 34, topPos + 52, 154, 20, label("power"), menu.throttle.get() / 100.0);
        }

        int percent() { return (int) Math.round(value * 100); }

        void sync(int percent) {
            if (percent == lastPercent) return;
            lastPercent = percent;
            value = percent / 100.0;
            updateMessage();
        }

        @Override protected void updateMessage() {
            setMessage(Component.empty().append(label("power")).append(" " + percent() + "%"));
        }

        @Override protected void applyValue() {
            int percent = percent();
            if (percent == lastPercent) return;
            lastPercent = percent;
            send(percent);
        }
    }
}
