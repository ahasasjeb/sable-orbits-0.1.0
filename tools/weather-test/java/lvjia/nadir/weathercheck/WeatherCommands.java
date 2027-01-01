package lvjia.nadir.weathercheck;

import com.mojang.logging.LogUtils;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Drive the actual 1.21.1 command dispatcher, weather timer, and interpolation. */
@EventBusSubscriber(modid = Nadir.ID)
public final class WeatherCommands {
    private static final String SCENARIO = System.getProperty("nadir.weatherCase", "planetary");
    private static final BlockPos ORDINARY_PROBE = new BlockPos(1, 85, 1);

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void command(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var world = server.overworld();
        boolean planet = !SCENARIO.equals("ordinary");
        var data = (ServerLevelData)world.getLevelData();
        switch (server.getTickCount()) {
            case 10 -> {
                check(PlanetaryWorld.isSurface(world) == planet, "Wrong world preset");
                if (SCENARIO.equals("resume")) {
                    check(!world.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE), "Lost frozen cycle from old save");
                    check(data.isRaining() && data.isThundering() && data.getRainTime() == 98765 && data.getThunderTime() == 98765,
                            "Lost legacy command timers or storm flags");
                    LogUtils.getLogger().info("WEATHER_OLD_SAVE rain={} thunder={}", data.getRainTime(), data.getThunderTime());
                }
                command(server, "gamerule doWeatherCycle false");
                // WeatherCommand always operates on the Overworld, even when the command source is in the Nether.
                command(server, "execute in minecraft:the_nether run weather clear 1200t");
                if (planet) PlanetColumns.prepare(world);
                else world.getChunkAt(ORDINARY_PROBE);
                server.tickRateManager().requestGameToSprint(435);
            }
            case 115 -> {
                check(data.getClearWeatherTime() == 1200 && world.getRainLevel(1) == 0 && world.getThunderLevel(1) == 0, "Clear did not settle");
                sample(world, planet, false, false);
                command(server, "weather rain 18000t");
            }
            case 125 -> check(world.getRainLevel(1) > .09f && world.getRainLevel(1) < .11f && !world.isRaining(), "Vanilla 10-tick rain fade/threshold changed");
            case 220 -> {
                check(data.getRainTime() == 18000 && world.getRainLevel(1) == 1 && world.getThunderLevel(1) == 0, "Frozen rain changed");
                sample(world, planet, true, false);
                command(server, "weather thunder 54321t");
            }
            case 325 -> {
                check(data.getThunderTime() == 54321 && world.getRainLevel(1) == 1 && world.getThunderLevel(1) == 1, "Thunder did not settle/freeze");
                sample(world, planet, true, true);
                command(server, "weather clear 4321t");
            }
            case 430 -> {
                check(data.getClearWeatherTime() == 4321 && world.getRainLevel(1) == 0 && world.getThunderLevel(1) == 0, "Second clear did not settle");
                sample(world, planet, false, false);
                command(server, "gamerule doWeatherCycle true");
                command(server, "weather rain 6t");
            }
            case 433 -> check(data.isRaining() && data.getRainTime() == 3, "Enabled vanilla countdown did not advance");
            case 437 -> {
                check(!data.isRaining(), "Expired command did not return control to vanilla");
            }
        }
        if (server.getTickCount()>=437 && ShutterChecks.done()) {
            LogUtils.getLogger().info("WEATHER_VERIFIED {}", SCENARIO);
            server.halt(false);
        }
        check(server.getTickCount()<1200,"Camera queue did not complete");
    }

    private static void sample(ServerLevel world, boolean planetary, boolean rain, boolean thunder) {
        if (planetary) {
            PlanetColumns.sample(world, rain, thunder);
        } else {
            var p = ORDINARY_PROBE;
            check(world.isRainingAt(p) == rain, "Ordinary plains precipitation changed");
            world.setBlockAndUpdate(p.above(2), Blocks.GLASS.defaultBlockState());
            check(!world.isRainingAt(p), "Ordinary vanilla roof leaked");
            world.setBlockAndUpdate(p.above(2), Blocks.AIR.defaultBlockState());
        }
        var nether = world.getServer().getLevel(Level.NETHER);
        check(nether != null && !nether.isRainingAt(new BlockPos(0, 120, 0)), "Nether got planetary precipitation");
        LogUtils.getLogger().info("WEATHER_COMMAND {} rain={} thunder={}", SCENARIO, world.getRainLevel(1), world.getThunderLevel(1));
    }
}
