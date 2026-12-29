package dev.sableorbits.lab;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class FlightLabProgramTest {
    @Test
    void malformedRepliesDoNotConsumePendingRequest() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        String desk;
        try (var stream = getClass().getResourceAsStream("/dev/sableorbits/showcase/labdesk.lua")) {
            assertNotNull(stream);
            desk = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String source = "local run = function()\n" + desk + "\nend\n" + """
                local nonce, label, ran, closed
                local event, rows = 0, 0
                local function noop() end
                colors = {white=1, cyan=2, orange=3, black=4}
                print = noop
                term = {
                    isColor=function() return true end, clear=noop, clearLine=noop,
                    setCursorPos=noop, setBackgroundColor=noop, setTextColor=noop, write=noop,
                    blit=function(_, _, row) assert(#row == 48) rows = rows + 1 end
                }
                shell = {run=function(program) ran = program end}
                satcom = {
                    open=noop, close=function() closed = true end,
                    transmit=function(_, _, message) nonce = assert(message:match("^lab (%d+) ")) end
                }
                local function reply(data)
                    return "satcom_message", 42602, 42601, nonce .. " " .. data
                end
                os = {
                    startTimer=function() return 1 end,
                    getComputerLabel=function() return label end,
                    setComputerLabel=function(value) label = value end,
                    pullEventRaw=function()
                        event = event + 1
                        if event == 1 then return reply("image unknown 2 000") end
                        if event == 2 then return reply("status orbit 12.1 14.0 1000 120000 150.0 SUN") end
                        if event == 3 then assert(label == "Lab linked") return "char", "3" end
                        if event == 4 then return reply("image optical 1 000") end
                        if event == 5 then
                            assert(rows == 0)
                            local row = ("a"):rep(48)
                            return reply("image optical 1 " .. (row .. " "):rep(17) .. row)
                        end
                        if event == 6 then assert(label == "Lab photo") return "char", "1" end
                        if event == 7 then return "char", "7" end
                        return "terminate"
                    end
                }
                run()
                assert(closed and rows == 18 and ran == "/pulse.lua")
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@flight-lab", lua.globals()));
    }
}
