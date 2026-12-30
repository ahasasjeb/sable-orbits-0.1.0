package dev.sableorbits.network;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.sableorbits.SableOrbits;
import net.minecraft.Util;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Map;
import java.util.WeakHashMap;

public final class OrbitNetwork {
    private static final long ORBIT_REQUEST_INTERVAL_MS = 250;
    private final Map<ServerPlayer, Long> lastOrbitRequest = new WeakHashMap<>();

    public void register(RegisterPayloadHandlersEvent event) {
        // Both ends derive preset geometry and prediction constants from the same scale.
        var registrar = event.registrar("14");
        registrar.playToClient(SystemSnapshot.TYPE, SystemSnapshot.CODEC,
                (snapshot, context) -> SystemSnapshot.clientHandler.accept(snapshot));
        registrar.playToClient(OrbitFrame.TYPE, OrbitFrame.CODEC,
                (frame, context) -> OrbitFrame.clientHandler.accept(frame));
        registrar.playToServer(OrbitFrame.Request.TYPE, StreamCodec.unit(OrbitFrame.Request.INSTANCE), (request, context) -> {
            if (!(context.player() instanceof ServerPlayer player) || !SableOrbits.isSpace(player.level())) return;
            long now = Util.getMillis();
            Long previous = lastOrbitRequest.get(player);
            if (previous != null && now - previous < ORBIT_REQUEST_INTERVAL_MS) return;
            ServerLevel level = player.serverLevel();
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) return;
            lastOrbitRequest.put(player, now);
            context.reply(OrbitFrame.capture(container, SableOrbits.system(level, container), player.position()));
        });
    }

    public void clear() {
        lastOrbitRequest.clear();
    }
}
