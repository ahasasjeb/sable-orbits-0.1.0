package dev.sableorbits.satellite;

import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.IOException;

import static org.squiddev.cobalt.ValueFactory.valueOf;
import static org.squiddev.cobalt.ValueFactory.varargsOf;

/** Private interpreter per system. Never load a save, datapack or packet as code. */
final class Guidance {
    record Order(String mode, double speed, double steer, double damping, boolean level) {}
    private final LuaState lua = new LuaState();
    private final LuaClosure decide;

    Guidance() {
        try (var stream = Guidance.class.getResourceAsStream("/dev/sableorbits/autopilot.lua")) {
            CoreLibraries.standardGlobals(lua);
            decide = LoadState.load(lua, stream, "@autopilot.lua", lua.globals());
        } catch (LuaError | CompileException | IOException e) {
            throw new IllegalStateException("Cannot load flight program", e);
        }
    }

    Order update(String mission, boolean avoid, String attitude, double clearance, double eta,
                 boolean available, double distance, double speed, double acceleration) {
        try {
            var result = LuaThread.runMain(lua, decide, varargsOf(valueOf(mission), valueOf(avoid),
                    valueOf(attitude), valueOf(clearance), valueOf(eta), valueOf(available), valueOf(distance),
                    valueOf(speed), valueOf(acceleration)));
            return new Order(result.arg(1).checkString(), result.arg(2).checkDouble(), result.arg(3).checkDouble(),
                    result.arg(4).checkDouble(), result.arg(5).toBoolean());
        } catch (LuaError e) {
            throw new IllegalStateException("Invalid flight program", e);
        }
    }
}
