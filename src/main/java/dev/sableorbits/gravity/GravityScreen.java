package dev.sableorbits.gravity;

import dev.sableorbits.SableOrbits;
import dev.sableorbits.client.MachineScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import static dev.sableorbits.gravity.GravityMenu.*;

@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class GravityScreen extends MachineScreen<GravityMenu> {
    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(GravityDevices.GENERATOR_MENU.get(), GravityScreen::new);
    }

    private Button power, mode, shrink, grow, weaker, stronger;

    public GravityScreen(GravityMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 146);
    }

    @Override protected ItemStack icon() {
        return GravityDevices.GENERATOR.get().asItem().getDefaultInstance();
    }

    @Override protected String deviceId() {
        return GravityGenerator.id(menu.high.get() << 16 | menu.low.get() & 65535);
    }

    private static Component label(String name, Object... values) {
        return Component.translatable("gravity." + name, values);
    }

    @Override protected void init() {
        super.init();
        mode = button(10, 39, 118, label("auto"), () -> send(MODE));
        mode.setTooltip(Tooltip.create(label("hint")));
        power = button(132, 39, 80, label("on"), () -> send(POWER));
        shrink = button(10, 67, 22, Component.literal("−"), () -> send(SHRINK));
        grow = button(190, 67, 22, Component.literal("+"), () -> send(GROW));
        weaker = button(10, 91, 22, Component.literal("−"), () -> send(WEAKER));
        stronger = button(190, 91, 22, Component.literal("+"), () -> send(STRONGER));
        containerTick();
    }

    @Override protected void containerTick() {
        mode.setMessage(label(GravityGenerator.Mode.values()[menu.mode.get()].key()));
        power.setMessage(label(menu.enabled.get() == 1 ? "on" : "off"));
        shrink.active = menu.radius.get() > GravityVolume.MIN_RADIUS;
        grow.active = menu.radius.get() < GravityVolume.MAX_RADIUS;
        weaker.active = menu.strength.get() > GravityGenerator.MIN_STRENGTH;
        stronger.active = menu.strength.get() < GravityGenerator.MAX_STRENGTH;
    }

    @Override protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        super.renderLabels(g, mouseX, mouseY);
        center(g, label("radius", menu.radius.get()), 73);
        center(g, label("strength", menu.strength.get()), 97);
        Component status;
        if (menu.enabled.get() == 0) status = label("off");
        else if (menu.cells.get() != 0) status = label("volume", menu.cells.get());
        else status = label(menu.mode.get() == GravityGenerator.Mode.SEALED.ordinal() ? "leak" : "sphere");
        center(g, status, 123);
    }

    private void center(GuiGraphics g, Component text, int y) {
        g.drawString(font, text, (imageWidth - font.width(text)) / 2, y, TEXT, false);
    }
}
