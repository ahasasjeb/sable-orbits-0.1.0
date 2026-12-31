package lvjia.nadir.satellite;

import org.joml.Vector3d;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FlightComputerTest {
    @Test
    void savesOnlyAnExplicitPropulsionCutoffNotAnArmedCommand() {
        var legacy = new CompoundTag();
        var id = UUID.randomUUID();
        legacy.putUUID("target", id);
        legacy.putDouble("axis", 137);
        var flight = Satellite.load(legacy, null);
        assertEquals("orbit", flight.mode());
        flight.enterFreefall();
        assertTrue(flight.isDirty());
        assertEquals("freefall", flight.mode());
        var tag = flight.save(new CompoundTag(), null);
        assertTrue(tag.getBoolean("freefall"));
        var restored = Satellite.load(tag, null);
        assertEquals("freefall", restored.mode());
        assertEquals(id, restored.target());
        assertEquals(137, restored.radius());
        assertEquals(0, restored.jets());
        // A player-built craft also disarms on load or a lost CC heartbeat.
        restored.disarm();
        assertEquals("freefall", restored.mode());
        assertFalse(restored.avoid);
        restored.resume();
        assertFalse(restored.save(tag, null).contains("freefall"));
        assertEquals("orbit", Satellite.load(tag, null).mode());
        restored.mission = "waypoint";
        restored.disarm();
        assertEquals("coast", restored.mode());
    }

    @Test
    void freefallLeavesGravityAloneEvenWhenCoastingWouldSteer() {
        var guidance = new Guidance();
        var coast = guidance.update("coast", true, "level", -2, 0.2, true, 0, 0, 16);
        assertTrue(coast.steer() > 0 && coast.damping() > 0);
        var free = guidance.update("freefall", true, "level", -2, 0.2, true, 0, 0, 16);
        assertEquals(new Guidance.Order("freefall", 0, 0, 0, false), free);
        assertEquals(coast, guidance.update("coast", true, "level", -2, 0.2, true, 0, 0, 16));
    }

    @Test
    void unqualifiedCruiseBalancesImpulseAndHotelLoadOnlyAtDeparture() {
        assertEquals(3, Guidance.economyCruise(12, 50, -8));
        assertEquals(Math.sqrt(62.5), Guidance.economyCruise(12, 600, 0), 1e-12);
        assertEquals(Math.sqrt(62.5) / 2, Guidance.economyCruise(48, 600, 0), 1e-12);
        assertEquals(10, Guidance.economyCruise(12, 600, 10));
        assertEquals(12, Guidance.economyCruise(12, 1440, 0));
        assertEquals(12, Guidance.economyCruise(12, 700_000, 0));
    }

    @Test
    void bundledLuaControlsArbitration() {
        var guidance = new Guidance();
        var normal = guidance.update("orbit", true, "level", 4, 3, true, 2, 12, 16);
        assertEquals(0, normal.steer());
        assertTrue(normal.level() && normal.damping() > 0);
        var hazard = guidance.update("orbit", true, "level", -2, 0.2, true, 2, 12, 16);
        assertEquals(1, hazard.steer());
        var manual = guidance.update("impact", false, "free", -3, 1, true, 20, 5, 16);
        assertEquals(5, manual.speed());
        assertEquals(0, manual.steer());
        assertEquals(0, manual.damping());
        var missing = guidance.update("impact", true, "damp", 3, 3, false, 0, 8, 16);
        assertEquals("orbit", missing.mode());
        var close = guidance.update("rendezvous", true, "level", 4, 1, true, 1, 12, 16);
        assertTrue(close.speed() < 1);
    }

    @Test
    void sweepRejectsDivergenceAndFindsHeadOnEscape() {
        var sensor = new Proximity();
        var id = UUID.randomUUID();
        sensor.reset(new Vector3d(), new Vector3d(5, 0, 0), 1.5);
        sensor.check(id, new Vector3d(-6, 0, 0), new Vector3d(), 1);
        sensor.check(id, new Vector3d(10, 5, 0), new Vector3d(), 1);
        assertNull(sensor.threat);
        sensor.check(id, new Vector3d(10, 0, 0), new Vector3d(), 1);
        assertEquals(id, sensor.threat);
        assertEquals(2, sensor.eta);
        assertTrue(sensor.clearance < 0);
        assertEquals(1, sensor.escape.length(), 1e-10);
        assertEquals(0, sensor.escape.x, 1e-10);
    }

    @Test
    void customOrbitPreservesApsidesAndAreaRate() {
        double min = StationKeeping.orbitRadius(100, 0.4, 0);
        double max = StationKeeping.orbitRadius(100, 0.4, Math.PI);
        assertEquals(60, min, 1e-8);
        assertEquals(140, max, 1e-8);
        assertEquals(StationKeeping.angularRate(1, 100, 0.4, min) * min * min,
                StationKeeping.angularRate(1, 100, 0.4, max) * max * max, 1e-8);
    }

    @Test
    void missionDefaultsOnlyApplyToOmittedArguments() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        var program = Files.readString(Path.of("src/main/resources/data/computercraft/lua/rom/programs/orbits/mission.lua"));
        String source = "local mission = function(...)\n" + program + "\nend\n" + """
                local calls = 0
                orbit = {
                    setOrbit = function(body, axis, phase, tilt, node, e)
                        calls = calls + 1
                        assert(body == "earth" and axis == 160 and tilt == 20 and e == .1)
                    end,
                    attitude = function() error("tracking", 0) end
                }
                assert(not pcall(mission, "earth", "typo"))
                assert(not pcall(mission, "earth", "160", "bad"))
                assert(not pcall(mission, "earth", "160", "20", "bad"))
                assert(calls == 0)
                local ok, msg = pcall(mission)
                assert(not ok and msg == "tracking" and calls == 1)
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@mission", lua.globals()));
    }

    @Test
    void examplesCompileWithCobalt() throws Exception {
        var state = new LuaState();
        try (var programs = Files.list(Path.of("src/main/resources/data/computercraft/lua/rom/programs/orbits"))) {
            var files = programs.toList();
            assertTrue(files.size() >= 10);
            assertFalse(files.stream().anyMatch(f -> f.getFileName().toString().equals("labflight.lua")));
            for (var file : files) try (var stream = Files.newInputStream(file)) {
                LoadState.load(state, stream, "@" + file.getFileName(), state.globals());
            }
        }
        for (var name : List.of("labflight", "labdesk")) {
            try (var stream = getClass().getResourceAsStream("/lvjia/nadir/showcase/" + name + ".lua")) {
                assertNotNull(stream);
                LoadState.load(state, stream, "@" + name + ".lua", state.globals());
            }
        }
    }

    @Test
    void receiverRequiresLocalPolicyAndHonorsItsDecisions() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        String program = Files.readString(Path.of("src/main/resources/data/computercraft/lua/rom/programs/orbits/onboard.lua"));
        String source = "local onboard = function(...)\n" + program + "\nend\n" + """
                local sent, opened, calls = {}, false, 0
                print, printError = function() end, error
                table.unpack = table.unpack or unpack
                orbit = {
                    isOnboard = function() return true end,
                    capture = function(band, w, h)
                        assert(band == "optical" and w == 6144 and h == 3456)
                        calls = calls + 1
                        return 17
                    end
                }
                satcom = {
                    open = function() opened = true end,
                    close = function() opened = false end,
                    transmit = function(ch, reply, msg) table.insert(sent, msg) end
                }
                local requests = {"1 key capture optical 6144 3456", "2 bad capture optical 1 1", "3 key impact earth"}
                os = {pullEventRaw = function()
                    if #requests == 0 then return "terminate" end
                    return "satcom_message", 4815, 7000, table.remove(requests, 1), "link"
                end}
                loadfile = function() return nil, "missing policy" end
                assert(not pcall(onboard, "4815") and not opened)
                loadfile = function() return function() return function(ch, reply, key, op)
                    return key == "key" and op == "capture"
                end end end
                onboard("4815")
                assert(calls == 1 and #sent == 1 and sent[1] == "1 ok 17" and not opened)
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@authorization", lua.globals()));
    }
}
