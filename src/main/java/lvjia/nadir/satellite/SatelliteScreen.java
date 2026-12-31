package lvjia.nadir.satellite;

import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import java.util.Locale;

import static lvjia.nadir.satellite.SatelliteMenu.Action.*;

@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
public final class SatelliteScreen extends AbstractContainerScreen<SatelliteMenu> {
    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Workshop.MENU.get(), SatelliteScreen::new);
    }

    private static final Celestial[] TYPES = Celestial.values();
    private static final int TEXT = 0xff404040;

    public SatelliteScreen(SatelliteMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 228;
        imageHeight = 184;
    }

    @Override
    protected void init() {
        super.init();
        row(36, "<<", PREVIOUS_GROUP, "<", PREVIOUS, ">", NEXT, ">>", NEXT_GROUP);
        row(76, "-10", MINUS_TEN, "-", MINUS_ONE, "+", PLUS_ONE, "+10", PLUS_TEN);
        row(116, "-30", BACK_30, "-5", BACK_5, "+5", FORWARD_5, "+30", FORWARD_30);
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(leftPos + 10, topPos + 153, 102, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("satellite.apply"), b -> send(APPLY))
                .bounds(leftPos + 116, topPos + 153, 102, 20).build());
    }

    private void row(int y, String a, SatelliteMenu.Action first, String b, SatelliteMenu.Action second,
                     String c, SatelliteMenu.Action third, String d, SatelliteMenu.Action fourth) {
        button(10, y, a, first);
        button(40, y, b, second);
        button(160, y, c, third);
        button(190, y, d, fourth);
    }

    private void button(int x, int y, String text, SatelliteMenu.Action action) {
        addRenderableWidget(Button.builder(Component.literal(text), b -> send(action))
                .bounds(leftPos + x, topPos + y, 28, 20).build());
    }

    private void send(SatelliteMenu.Action action) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action.ordinal());
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        g.fill(x + 2, y, x + w - 2, y + h, 0xff000000);
        g.fill(x, y + 2, x + w, y + h - 2, 0xff000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xff555555);
        g.fill(x + 1, y + 1, x + w - 3, y + h - 3, 0xffffffff);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xffc6c6c6);
        for (int row = 36; row <= 116; row += 40) {
            g.fill(x + 70, y + row, x + 158, y + row + 20, 0xffffffff);
            g.fill(x + 70, y + row, x + 157, y + row + 19, 0xff373737);
            g.fill(x + 71, y + row + 1, x + 157, y + row + 19, 0xff555555);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 10, 10, TEXT, false);
        int percent = menu.charge.get();
        g.drawString(font, Component.translatable("satellite.energy", percent), 10, 140,
                percent < 15 ? 0xffaa2222 : TEXT, false);
        g.fill(116, 141, 218, 148, 0xff373737);
        g.fill(117, 142, 117 + percent, 147, percent < 15 ? 0xffcc4333 : 0xff63bb45);
        int tenths = (menu.massHigh.get() << 16) | (menu.massLow.get() & 0xffff);
        var mass = Component.translatable("satellite.mass", String.format(Locale.ROOT, "%.1f", tenths / 10.0));
        g.drawString(font, mass, 218 - font.width(mass), 10, TEXT, false);
        g.drawString(font, Component.translatable("satellite.target"), 10, 25, TEXT, false);
        g.drawString(font, Component.translatable("satellite.radius"), 10, 65, TEXT, false);
        g.drawString(font, Component.translatable("satellite.phase"), 10, 105, TEXT, false);
        int index = menu.type.get();
        if (index >= 0 && index < TYPES.length) {
            Celestial type = TYPES[index];
            var name = Component.translatable("satellite.body." + type.id());
            if (type.fragment()) name.append(" #" + menu.number.get());
            g.drawCenteredString(font, name, 114, 42, 0xffffffff);
        }
        String axis = menu.fraction.get() == 0 ? Integer.toString(menu.distance.get()) :
                String.format(Locale.ROOT, "%.3f", menu.distance.get() + menu.fraction.get() / 1000.0);
        g.drawCenteredString(font, axis, 114, 82, 0xffffffff);
        g.drawCenteredString(font, menu.angle.get() + "°", 114, 122, 0xffffffff);
    }
}
