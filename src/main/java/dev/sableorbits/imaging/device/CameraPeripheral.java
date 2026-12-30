package dev.sableorbits.imaging.device;

import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import dev.sableorbits.imaging.CameraFrame;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Only a normally connected CC peripheral may control this particular loaded camera. */
public final class CameraPeripheral implements IPeripheral {
    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(PeripheralCapability.get(), CameraDevices.ENTITY.get(),
                (entity, face) -> new CameraPeripheral(entity));
    }

    private final CameraEntity device;

    private CameraPeripheral(CameraEntity device) { this.device = device; }

    @Override public String getType() { return "orbit_camera"; }
    @Override public boolean equals(IPeripheral other) {
        return other instanceof CameraPeripheral peripheral && device == peripheral.device;
    }

    private void check() throws LuaException {
        // A cached CC peripheral must not reactivate a replaced or unloaded block entity.
        try { device.requireAttached(); }
        catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final String getID() throws LuaException {
        check();
        try { return device.id(); }
        catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> pose(IArguments args) throws LuaException {
        check();
        try {
            return device.pose(args.optFiniteDouble(0, 0), args.optFiniteDouble(1, 0), args.optFiniteDouble(2, 0));
        } catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> status() throws LuaException {
        check();
        try {
            var info = new LinkedHashMap<String, Object>();
            info.put("id", device.id());
            info.put("pose", device.pose(0, 0, 0));
            var print = device.camera().printable();
            if (print != null) info.put("lastPrint", Map.of("id", print.getInt("id"),
                    "tick", print.getLong("tick"), "band", print.getString("band")));
            return info;
        } catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    private static int whole(double value, int min, int max) throws LuaException {
        if (!(value >= min && value <= max) || value != Math.rint(value))
            throw new LuaException("Expected an integer in " + min + ".." + max);
        return (int) value;
    }

    @LuaFunction(mainThread = true)
    public final int capture(IArguments args) throws LuaException {
        check();
        CameraFrame.Band band;
        try {
            band = CameraFrame.Band.valueOf(args.optString(0, "optical").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) { throw new LuaException("Choose optical, infrared, ultraviolet or depth"); }
        try {
            return device.capture(band, whole(args.optFiniteDouble(1, 640), 1, 6144),
                    whole(args.optFiniteDouble(2, 360), 1, 3456), args.optFiniteDouble(3, 60),
                    args.optFiniteDouble(4, 0), args.optFiniteDouble(5, 0), args.optFiniteDouble(6, 0));
        } catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> photo(IArguments args) throws LuaException {
        check();
        try { return device.camera().status(whole(args.getFiniteDouble(0), 1, Integer.MAX_VALUE)); }
        catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final byte[] readPhoto(IArguments args) throws LuaException {
        check();
        try { return device.camera().read(whole(args.getFiniteDouble(0), 1, Integer.MAX_VALUE),
                whole(args.getFiniteDouble(1), 1, Integer.MAX_VALUE)); }
        catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }

    @LuaFunction(mainThread = true)
    public final byte[] readPixels(IArguments args) throws LuaException {
        check();
        try {
            return device.camera().readPixels(whole(args.getFiniteDouble(0), 1, Integer.MAX_VALUE),
                    whole(args.getFiniteDouble(1), 0, 6143), whole(args.getFiniteDouble(2), 0, 3455),
                    whole(args.getFiniteDouble(3), 1, 4096), whole(args.getFiniteDouble(4), 1, 64));
        } catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
    }
}
