package dev.sableorbits.mixin;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Enumerate existing parent-space holders without requesting tickets or loading any chunk. */
@Mixin(ChunkMap.class)
public interface CameraChunkAccess {
    @Invoker("getChunks")
    Iterable<ChunkHolder> sableOrbits$cameraChunks();
}
