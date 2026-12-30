package dev.sableorbits.thruster;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class EngineProgramTest {
    @Test
    void rejectsBadCommandsBeforeRenamingOrFiring() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        var program = Files.readString(Path.of("src/main/resources/data/computercraft/lua/rom/programs/orbits/engine.lua"));
        var source = """
                local called, alias = 0, "port"
                local engine = {
                    status=function() return {id="#a",alias=alias,advanced=true} end,
                    setAlias=function(s) alias=s end,
                    pulse=function(power,ticks)
                        assert(power==40 and ticks==20)
                        called=called+1
                    end
                }
                peripheral = {find=function() return engine end}
                local function command(...)
                """ + program + """
                end
                assert(not pcall(command, "", "40"))
                assert(not pcall(command, "#a", "40", "bad", "changed"))
                assert(not pcall(command, "#a", "40", "1.5"))
                assert(not pcall(command, "#a", "101", "20", "changed"))
                assert(called==0 and alias=="port")
                command("PORT", "40")
                command("#a", "40", "20", "stern")
                assert(called==2 and alias=="stern")
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@test-engine", lua.globals()));
    }
}
