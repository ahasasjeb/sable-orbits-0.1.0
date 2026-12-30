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
                    isColor=function() return true end, getSize=function() return 51, 19 end, clear=noop, clearLine=noop,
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
    @Test
    void lineClippingUsesTerminalWidthAndPreservesUtf8Boundaries() throws Exception {
        String desk;
        try (var stream = getClass().getResourceAsStream("/dev/sableorbits/showcase/labdesk.lua")) {
            assertNotNull(stream);
            desk = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (boolean unicodeMode : new boolean[]{false, true}) {
            var lua = new LuaState();
            CoreLibraries.standardGlobals(lua);
            String source = "local run = function()\n" + desk + "\nend\n"
                    + "local unicodeMode = " + unicodeMode + "\n" + """
                    local raw = string.len
                    local event, y, notice, nonce, calls = 0, 0, nil, nil, 0
                    local function noop() end
                    if unicodeMode then
                        -- Model the addon's one-cell-per-codepoint clipping API.
                        unicode = {sub=function(s, i, j)
                            assert(i == 1 and j == 10)
                            calls = calls + 1
                            local stop = utf8.offset(s, j + 1)
                            return stop and s:sub(1, stop - 1) or s
                        end}
                    end
                    colors = {white=1, cyan=2, orange=3, black=4}
                    print = noop
                    term = {
                        isColor=function() return true end, getSize=function() return 10, 19 end,
                        clear=noop, clearLine=noop, setBackgroundColor=noop, setTextColor=noop,
                        setCursorPos=function(_, row) y = row end,
                        write=function(s) if y == 12 then notice = s end end
                    }
                    satcom = {
                        open=noop, close=noop,
                        transmit=function(_, _, message) nonce = assert(message:match("^lab (%d+) ")) end
                    }
                    local function reply(data)
                        return "satcom_message", 42602, 42601, nonce .. " error " .. data
                    end
                    os = {
                        startTimer=function() return 1 end,
                        pullEventRaw=function()
                            event = event + 1
                            if event == 1 then return reply("中文，标点！测试结束") end
                            if event == 2 then
                                assert(notice == (unicodeMode and "  中文，标点！测试" or "  中文"))
                                assert(utf8.len(notice))
                                if unicodeMode then assert(calls > 0) end
                                return "char", "1"
                            end
                            if event == 3 then return reply("abc") end
                            if event == 4 then
                                assert(notice == "  abc")
                                if unicodeMode then return "terminate" end
                                return "char", "1"
                            end
                            if event == 5 then
                                return reply("abcdefg" .. string.char(128,128) .. "end")
                            end
                            if event == 6 then
                                assert(notice == "  abcdefg" .. string.char(128) and raw(notice) == 10)
                                return "char", "1"
                            end
                            if event == 7 then return reply("a" .. string.char(128) .. "bbbbb中文") end
                            if event == 8 then assert(notice == "  a" .. string.char(128) .. "bbbbb") end
                            return "terminate"
                        end
                    }
                    run()
                    """;
            var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
            LuaThread.runMain(lua, LoadState.load(lua, stream, "@flight-lab-width-" + unicodeMode, lua.globals()));
        }
    }
}
