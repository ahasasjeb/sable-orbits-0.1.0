package dev.sableorbits.mixin;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.sableorbits.SableOrbits;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(value = SubLevelHoldingChunkMap.class, remap = false)
abstract class OrbitLoadMixin {
    @Shadow @Final private ServerSubLevelContainer container;

    // A single ticket can load a whole dependency chain, including other ticket holders.
    @Inject(method = "snatchAndLoad", at = @At("HEAD"), cancellable = true)
    private void skipLoadedBody(GlobalSavedSubLevelPointer pointer, UUID id, CallbackInfo ci) {
        if (SableOrbits.isSpace(container.getLevel()) && container.getSubLevel(id) != null) ci.cancel();
    }
}
