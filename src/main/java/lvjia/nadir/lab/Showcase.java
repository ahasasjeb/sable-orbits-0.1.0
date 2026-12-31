package lvjia.nadir.lab;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.command.OrbitCommands;
import lvjia.nadir.fleet.Fleet;
import lvjia.nadir.universe.Celestial;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;

/** The preset's biome survives serialization of the flat generator into level.dat. */
@EventBusSubscriber(modid = Nadir.ID)
public final class Showcase extends SavedData {
    private static final ResourceLocation LAB = ResourceLocation.fromNamespaceAndPath(Nadir.ID, "flight_lab");
    private static final String FILE = "sable_orbits_flight_lab";
    private static final Factory<Showcase> FACTORY = new Factory<>(Showcase::new, Showcase::load, null);
    private static final BlockPos BASE = new BlockPos(0, -61, 0);
    private static final BlockPos SPAWN = BASE.offset(0, 1, 3);
    private boolean ready;

    private static Showcase load(CompoundTag tag, HolderLookup.Provider provider) {
        var state = new Showcase();
        state.ready = tag.getBoolean("ready");
        return state;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.putBoolean("ready", ready);
        return tag;
    }

    public static boolean isLab(ChunkGenerator generator) {
        return generator instanceof FlatLevelSource flat
                && flat.settings().getBiome().is(LAB);
    }

    private static Showcase state(ServerLevel ground) {
        return isLab(ground.getChunkSource().getGenerator()) ? ground.getDataStorage().get(FACTORY, FILE) : null;
    }

    @SubscribeEvent
    public static void prepare(ServerStartedEvent event) {
        var server = event.getServer();
        var ground = server.overworld();
        if (!isLab(ground.getChunkSource().getGenerator()) || ground.getDataStorage().get(FACTORY, FILE) != null) return;
        ground.getDataStorage().computeIfAbsent(FACTORY, FILE).setDirty();
        server.setDifficulty(Difficulty.PEACEFUL, true);
        server.setDefaultGameType(GameType.CREATIVE);
        ground.setDefaultSpawnPos(SPAWN, 180);
        ground.setDayTime(5000);
        var rules = ground.getGameRules();
        rules.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DOFIRETICK).set(false, server);
    }

    @SubscribeEvent
    public static void install(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() != 3) return;
        var ground = server.overworld();
        var marker = state(ground);
        if (marker == null || marker.ready) return;
        var space = server.getLevel(ResourceKey.create(Registries.DIMENSION, Nadir.SPACE));
        if (space == null || !Nadir.COMPUTERS) {
            LogUtils.getLogger().warn("Flight Lab needs CC: Tweaked and the Space dimension");
            return;
        }

        var container = SubLevelContainer.getContainer(space);
        if (container == null) return;
        var solar = Nadir.system(space, container);
        solar.generate(container);
        var craft = solar.find(container, Celestial.SATELLITE);
        if (craft == null) return;
        var anchor = craft.getPlot().getCenterBlock();
        if (!ground.isEmptyBlock(BASE.above(2)) || !space.isEmptyBlock(anchor.below())) return;
        try {
            ShowcaseLab.install(ground, BASE, space, anchor);
            marker.ready = true;
            marker.setDirty();
            // Integrated clients can receive their initial command tree before tick three.
            server.getPlayerList().getPlayers().forEach(server.getCommands()::sendCommands);
            LogUtils.getLogger().info("Nadir Flight Lab installed");
        } catch (IOException e) {
            LogUtils.getLogger().error("Flight Lab could not write the example programs", e);
        }
    }

    @SubscribeEvent
    public static void welcome(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        var lab = state(level.getServer().overworld());
        if (lab == null) return;
        var player = event.getEntity();
        if (player instanceof ServerPlayer viewer && level == level.getServer().overworld()
                && viewer.blockPosition().equals(SPAWN) && viewer.getYRot() == 0)
            viewer.teleportTo(level, viewer.getX(), viewer.getY(), viewer.getZ(), 180, 0);
        if (!Nadir.COMPUTERS) player.sendSystemMessage(Component.translatable("satellite.no_cc"));
        else player.sendSystemMessage(Component.translatable("lab.welcome"));
    }

    private static boolean available(CommandSourceStack source) {
        var server = source.getServer();
        var lab = state(server.overworld());
        return lab != null && lab.ready && Nadir.COMPUTERS && source.getPlayer() != null
                && (source.hasPermission(2) || server.isSingleplayerOwner(source.getPlayer().getGameProfile()));
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("flightlab").requires(Showcase::available)
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    player.teleportTo(ctx.getSource().getServer().overworld(), SPAWN.getX() + 0.5, SPAWN.getY(),
                            SPAWN.getZ() + 0.5, 180, 0);
                    return 1;
                })
                .then(Commands.literal("satellite").executes(ctx -> OrbitCommands.viewBody(ctx.getSource(), Celestial.SATELLITE)))
                .then(Commands.literal("fleet").executes(ctx -> Fleet.view(ctx.getSource(), 0))
                        .then(Commands.argument("number", IntegerArgumentType.integer(1, 100))
                                .executes(ctx -> Fleet.view(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "number"))))));
    }
}
