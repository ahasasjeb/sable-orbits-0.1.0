package lvjia.nadir.weathercheck;

import com.mojang.logging.LogUtils;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Deliberately uses only old, public APIs: this half can run on a pre-feature checkout. */
@EventBusSubscriber(modid = Nadir.ID)
public final class OldWeatherSave {
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() != 10) return;
        if (!PlanetaryWorld.isSurface(server.overworld())) throw new AssertionError("Not a planetary save");
        var source = server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(source, "gamerule doWeatherCycle false");
        server.getCommands().performPrefixedCommand(source, "weather thunder 98765t");
        var data = (ServerLevelData)server.overworld().getLevelData();
        if (!data.isRaining() || !data.isThundering() || data.getRainTime() != 98765 || data.getThunderTime() != 98765) {
            throw new AssertionError("Vanilla storm not written by command");
        }
        server.saveEverything(false, true, true);
        LogUtils.getLogger().info("WEATHER_VERIFIED prepare");
        server.halt(false);
    }
}
