package dev.sableorbits.satellite;

import dev.sableorbits.SableOrbits;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class SatelliteSounds {
    public static final DeferredRegister<SoundEvent> EVENTS = DeferredRegister.create(Registries.SOUND_EVENT, SableOrbits.ID);
    static final Supplier<SoundEvent> FABRICATE = EVENTS.register("fabricate", SoundEvent::createVariableRangeEvent);
    public static final Supplier<SoundEvent> JET = EVENTS.register("satellite.jet", SoundEvent::createVariableRangeEvent);
    static final Supplier<SoundEvent> BURN = EVENTS.register("satellite.burn", SoundEvent::createVariableRangeEvent);
    static final Supplier<SoundEvent> CONFIRM = EVENTS.register("satellite.confirm", SoundEvent::createVariableRangeEvent);

    private SatelliteSounds() {}
}
