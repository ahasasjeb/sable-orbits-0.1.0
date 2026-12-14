package dev.sableorbits.mixin;

import dev.sableorbits.SableOrbits;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
abstract class SpaceChunkMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    @Inject(method = "scheduleUnload", at = @At("HEAD"), cancellable = true)
    private void keepActiveChunks(long pos, ChunkHolder holder, CallbackInfo ci) {
        // A moving body can re-acquire a chunk before its earlier unload callback runs.
        // A stale retry can otherwise keep requeuing itself in the server shutdown loop.
        if (SableOrbits.isSpace(level) && pendingUnloads.get(pos) != holder) ci.cancel();
    }
}
