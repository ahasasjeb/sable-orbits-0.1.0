package dev.sableorbits.gravity;

import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

import java.util.Map;

public final class GravityPeripheral implements IPeripheral {
    private final GravityGenerator generator;

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(PeripheralCapability.get(), GravityDevices.GENERATOR_ENTITY.get(),
                (generator, side) -> new GravityPeripheral(generator));
    }

    private GravityPeripheral(GravityGenerator generator) { this.generator = generator; }

    @Override public String getType() { return "orbit_gravity"; }
    @Override public boolean equals(IPeripheral other) {
        return other instanceof GravityPeripheral peripheral && generator == peripheral.generator;
    }

    private void check() throws LuaException {
        if (generator.isRemoved() || generator.getLevel() == null) throw new LuaException("Gravity generator detached");
        generator.identify();
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> status() throws LuaException {
        check();
        return Map.of("id", GravityGenerator.id(generator.serial), "mode", generator.mode.key(),
                "enabled", generator.enabled, "active", generator.effective(), "radius", generator.radius,
                "gravity", generator.strength, "open", generator.open(), "volume", generator.cells(),
                "maxRadius", GravityVolume.MAX_RADIUS, "maxVolume", GravityVolume.MAX_CELLS);
    }

    @LuaFunction(mainThread = true)
    public final void setEnabled(boolean enabled) throws LuaException {
        check();
        generator.configure(enabled, generator.mode, generator.radius, generator.strength);
    }

    @LuaFunction(mainThread = true)
    public final void setMode(String mode) throws LuaException {
        check();
        GravityGenerator.Mode value = switch (mode) {
            case "auto" -> GravityGenerator.Mode.AUTO;
            case "open" -> GravityGenerator.Mode.OPEN;
            case "sealed" -> GravityGenerator.Mode.SEALED;
            default -> throw new LuaException("Expected auto, open or sealed");
        };
        generator.configure(generator.enabled, value, generator.radius, generator.strength);
    }

    @LuaFunction(mainThread = true)
    public final void setGravity(double percent) throws LuaException {
        check();
        if (!(percent >= GravityGenerator.MIN_STRENGTH && percent <= GravityGenerator.MAX_STRENGTH))
            throw new LuaException("Expected 25..200 percent");
        generator.configure(generator.enabled, generator.mode, generator.radius, (int) Math.round(percent));
    }

    @LuaFunction(mainThread = true)
    public final void setRadius(double blocks) throws LuaException {
        check();
        if (blocks != (int) blocks || blocks < GravityVolume.MIN_RADIUS || blocks > GravityVolume.MAX_RADIUS)
            throw new LuaException("Expected integer radius of 2..16 blocks");
        generator.configure(generator.enabled, generator.mode, (int) blocks, generator.strength);
    }
}
