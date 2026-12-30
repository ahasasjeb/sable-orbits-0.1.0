package dev.sableorbits.mixin;

import dev.sableorbits.satellite.SatelliteRadio;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dan200.computercraft.shared.peripheral.modem.wireless.WirelessNetwork", remap = false)
abstract class RadioMixin {
    @Inject(method = "tryTransmit", at = @At("HEAD"), cancellable = true, require = 0)
    private static void filterSatellite(@Coerce Object receiver, @Coerce Object packet, double range,
                                        boolean universal, CallbackInfo ci) {
        if (universal && SatelliteRadio.blocked(receiver, packet)) ci.cancel();
    }
}
