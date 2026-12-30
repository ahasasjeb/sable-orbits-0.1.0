package dev.sableorbits.satellite;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class RadioProgramTest {
    private static final String PROGRAMS = "/data/computercraft/lua/rom/programs/orbits/";
    private static final String BYTE_LENGTH_SETUP = """
            local raw = string.len
            local rawCalls = 0
            if unicodeMode then
                -- Unicode Support 1.0.4 exposes the original byte-length function,
                -- but replaces string.len and patches # for valid UTF-8 strings.
                -- Spy on the byte API too, so this test detects an accidental # on
                -- stock Cobalt where the VM operator itself cannot be patched.
                unicode = {byte_len = function(s) rawCalls = rawCalls + 1 return raw(s) end}
                string.len = function(s) return utf8.len(s) or raw(s) end
                local chinese = string.char(228, 184, 173)
                assert(string.len(chinese) == 1 and unicode.byte_len(chinese) == 3)
                rawCalls = 0
            end
            table.unpack = table.unpack or unpack
            local function noop() end
            print = noop
            """;

    private void run(String resource, String body) throws Exception {
        String program;
        try (var stream = getClass().getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            program = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (boolean unicodeMode : new boolean[]{false, true}) {
            var lua = new LuaState();
            CoreLibraries.standardGlobals(lua);
            String source = "local unicodeMode = " + unicodeMode + "\n"
                    + BYTE_LENGTH_SETUP
                    + "local program = function(...)\n" + program + "\nend\n" + body;
            var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
            LuaThread.runMain(lua, LoadState.load(lua, stream, "@radio-" + unicodeMode, lua.globals()));
        }
    }

    @Test
    void downloaderPreservesBinaryChunksAndRejectsTruncatedChunk() throws Exception {
        run(PROGRAMS + "ground.lua", """
                local first = string.char(137,80,78,71,13,10,26,10) .. ("x"):rep(12288-8)
                -- A binary chunk may coincidentally consist of valid UTF-8 bytes.
                -- These three bytes have one Unicode character but a three-byte size.
                local tail = string.char(228,184,173)
                local declared = raw(first) + raw(tail)
                local final, reply, received, removed, closeCount, bad = "", nil, false, false, 0, false
                settings = {get=function(_, fallback) return fallback end}
                os = {
                    getComputerID=function() return 1 end,
                    startTimer=function() return 1 end, cancelTimer=noop,
                    pullEvent=function() return "satcom_message", 10001, 4815, reply end
                }
                shell = {resolve=function(path) return path end}
                textutils = {unserialize=function(data)
                    assert(data == "info") return {progress=100, bytes=declared, chunks=2}
                end}
                satcom = {
                    open=noop, close=function() closeCount = closeCount + 1 end,
                    transmit=function(_, _, request)
                        local id, action, args = request:match("^(%d+) key (%w+) (.*)$")
                        assert(id and action)
                        if action == "photo" then
                            reply = id .. " ok info"
                        else
                            assert(action == "chunk")
                            local chunk = assert(tonumber(args:match("^7 (%d+)$")))
                            local data = chunk == 1 and first or (bad and "x" or tail)
                            reply = id .. " ok " .. data
                        end
                    end
                }
                fs = {
                    exists=function() return false end, getFreeSpace=function() return "unlimited" end,
                    getDir=function() return "" end, getSize=function() return raw(final) end,
                    delete=function() removed = true final = "" end,
                    open=function(_, mode)
                        assert(mode == "wb") received = true
                        return {write=function(part) final = final .. part end, close=noop}
                    end
                }
                program("key", "download", "7", "photo.png")
                assert(received and not removed and final == first .. tail and closeCount == 1)
                if unicodeMode then assert(rawCalls == 2, "must check both chunk byte lengths") end
                bad, final, received = true, "", false
                assert(not pcall(program, "key", "download", "7", "photo.png"))
                assert(received and removed and final == "" and closeCount == 2)
                """);
    }

    @Test
    void receiverMeasuresByteLimitWithoutChangingTableArguments() throws Exception {
        run(PROGRAMS + "onboard.lua", """
                local chinese = string.char(228,184,173)
                -- len("1 " .. token .. " capture optical 640 360") == 512 bytes.
                local suffix = " capture optical 640 360"
                local token = chinese:rep(161) .. ("a"):rep(512 - 2 - raw(suffix) - 161*3)
                local accepted = "1 " .. token .. suffix
                local rejected = "2 " .. token .. "a" .. suffix
                assert(raw(accepted) == 512 and raw(rejected) == 513)
                local requests = {accepted, rejected}
                local sent, calls, checked, closed = {}, 0, 0, false
                orbit = {
                    isOnboard=function() return true end,
                    capture=function(band,w,h)
                        assert(band == "optical" and w == 640 and h == 360)
                        calls = calls + 1 return 17
                    end
                }
                loadfile = function() return function() return function(_,_,key,op,args)
                    checked = checked + 1
                    assert(key == token and op == "capture" and #args == 3)
                    return true
                end end end
                satcom = {
                    open=noop, close=function() closed = true end,
                    transmit=function(_,_,msg) table.insert(sent, msg) end
                }
                printError = error
                os = {pullEventRaw=function()
                    if #requests == 0 then return "terminate" end
                    return "satcom_message", 4815, 7000, table.remove(requests, 1), "link"
                end}
                program("4815")
                assert(calls == 1 and checked == 1 and #sent == 1 and sent[1] == "1 ok 17" and closed)
                if unicodeMode then assert(rawCalls == 2, "must check both request byte lengths") end
                """);
    }

    @Test
    void flightLabPacketGuardUsesByteLength() throws Exception {
        run("/dev/sableorbits/showcase/labflight.lua", """
                local nonce = ("1"):rep(36)
                local accepted = "lab " .. nonce .. " status"
                local rejected = "lab " .. nonce .. "1 status"
                assert(raw(accepted) == 47 and raw(rejected) == 48)
                local requests = {accepted, rejected}
                local sent, closed = {}, false
                orbit = {
                    isOnboard=function() return true end,
                    telemetry=function() return {mode="orbit", altitude=12, mass=14} end,
                    power=function() return {charge=1000, capacity=120000, generated=150, eclipse=false} end
                }
                satcom = {
                    open=noop, close=function() closed = true end,
                    transmit=function(_,_,msg) table.insert(sent, msg) end
                }
                printError = error
                os = {
                    setComputerLabel=noop,
                    pullEventRaw=function()
                        if #requests == 0 then return "terminate" end
                        return "satcom_message", 42601, 42602, table.remove(requests, 1)
                    end
                }
                program()
                assert(closed and #sent == 1 and sent[1]:match("^" .. nonce .. " status "))
                if unicodeMode then assert(rawCalls == 2) end
                """);
    }
}
