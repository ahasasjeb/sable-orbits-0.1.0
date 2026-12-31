package lvjia.nadir.client;

import lvjia.nadir.Nadir;
import lvjia.nadir.lab.Showcase;
import lvjia.nadir.world.GenerationProgress;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.dimension.LevelStem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
public final class OrbitLoadingScreen extends Screen {
    // Mercury through Neptune, with compressed distances and orbital periods.
    private static final int[] COLORS = {0xffc9b4a1, 0xffffc875, 0xff59cfff, 0xffed805d,
            0xffe9a57e, 0xffebcb92, 0xff89e1d7, 0xff789df4};
    private static final int[] SIZES = {2, 3, 3, 2, 5, 4, 3, 3};
    private final long start = Util.getMillis();
    private long lastNarration;
    private Component heading;
    private Component status;
    private Component count = Component.empty();
    private GenerationProgress previous;

    private OrbitLoadingScreen(String preset) {
        super(Component.translatable("generator.sable_orbits." + preset));
        heading = title;
        status = title;
    }

    @SubscribeEvent
    public static void reset(ServerAboutToStartEvent event) {
        GenerationProgress.stage("spawn");
    }

    @SubscribeEvent
    public static void open(ScreenEvent.Opening event) {
        if (!(event.getNewScreen() instanceof LevelLoadingScreen)) return;
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        var stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(LevelStem.OVERWORLD);
        if (stem.type().value().effectsLocation().equals(PlanetaryWorld.SURFACE)) {
            event.setNewScreen(new OrbitLoadingScreen("planetary"));
        } else if (Showcase.isLab(stem.generator())) {
            event.setNewScreen(new OrbitLoadingScreen("flight_lab"));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void ready(ServerStartedEvent event) {
        GenerationProgress.stage("join");
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    protected boolean shouldNarrateNavigation() {
        return false;
    }

    @Override
    protected void updateNarratedWidget(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, heading, status, count);
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partial) {
        long now = Util.getMillis();
        var progress = GenerationProgress.current();
        if (progress.stage().equals("spawn")) {
            int percent = Math.clamp(minecraft.getProgressListener().getProgress(), 0, 100);
            status = Component.translatable("loading.sable_orbits.spawn", percent);
        } else if (progress != previous) {
            String key = "loading.sable_orbits." + progress.stage();
            heading = progress.body() == null ? title : Component.translatable("loading.sable_orbits.system",
                    progress.index(), GenerationProgress.BODY_COUNT);
            status = progress.body() == null ? Component.translatable(key)
                    : Component.translatable(key, Component.translatable("satellite.body." + progress.body().id()));
            count = progress.total() == 0 ? Component.empty()
                    : Component.translatable("loading.sable_orbits.chunks", progress.completed(), progress.total());
        }
        previous = progress;
        if (now - lastNarration >= 2000) {
            lastNarration = now;
            triggerImmediateNarration(true);
        }

        int x = width / 2, y = height / 2;
        gui.fillGradient(0, 0, width, height, 0xff050916, 0xff132442);
        gui.drawManaged(() -> drawOrbits(gui, x, y - 13, (now - start) * .001));
        gui.drawCenteredString(font, heading, x, y - 73, 0x94c9f8);
        gui.drawCenteredString(font, status, x, y + 33, 0xffffff);
        if (progress.total() > 0) {
            gui.fill(x - 80, y + 49, x + 80, y + 52, 0xff334566);
            gui.fill(x - 80, y + 49, x - 80 + 160 * progress.completed() / progress.total(), y + 52, 0xff69d9ef);
            gui.drawCenteredString(font, count, x, y + 60, 0xb1cee5);
        }
    }

    private static void drawOrbits(GuiGraphics gui, int x, int y, double seconds) {
        gui.fill(x - 10, y - 10, x + 10, y + 10, 0x25ffac39);
        gui.fill(x - 7, y - 7, x + 7, y + 7, 0xffffaf48);
        gui.fill(x - 7, y - 7, x + 5, y + 5, 0xffffdf87);
        for (int ring = 0; ring < COLORS.length; ring++) {
            int radius = 30 + 13 * ring;
            for (int i = 0; i < radius; i++) {
                double angle = i * Math.TAU / radius;
                int px = x + (int) Math.round(radius * Math.cos(angle));
                int py = y + (int) Math.round(radius * .31 * Math.sin(angle));
                gui.fill(px, py, px + 1, py + 1, 0xff374e70);
            }
            double angle = 2.4 * ring + seconds * 1.6 / (ring + 1);
            int px = x + (int) Math.round(radius * Math.cos(angle));
            int py = y + (int) Math.round(radius * .31 * Math.sin(angle));
            int size = SIZES[ring];
            gui.fill(px - size, py - size, px + size, py + size, COLORS[ring]);
            gui.fill(px - size, py - size, px + 1, py - size + 1, 0x88ffffff);
            if (ring == 5) gui.fill(px - 8, py, px + 8, py + 1, 0xffffe8bb);
        }
    }
}
