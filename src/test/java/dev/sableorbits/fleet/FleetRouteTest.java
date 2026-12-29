package dev.sableorbits.fleet;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class FleetRouteTest {
    @Test
    void seedsFavorMoreShipsAndRepeatEveryRoute() {
        var counts = new BitSet();
        int total = 0, fleets = 0;
        var missions = new HashSet<FleetRoute.Mission>();
        for (long seed = 0; seed < 2048; seed++) {
            var routes = FleetRoute.plan(seed);
            counts.set(routes.length);
            assertArrayEquals(routes, FleetRoute.plan(seed));
            total += routes.length;
            for (var route : routes) {
                missions.add(route.mission());
                if (route.mission() == FleetRoute.Mission.SHUTTLE) assertNotEquals(route.primary(), route.second());
                if (route.mission() == FleetRoute.Mission.IMPACT) assertEquals(0, route.weave());
                if (route.formation() == 0) continue;
                var leader = routes[route.formation() - 1];
                assertTrue(route.avoids());
                assertEquals(leader.speed(), route.speed());
                assertEquals(leader.phase(), route.phase());
                assertEquals(leader.primary(), route.primary());
                assertEquals(leader.size(), route.size());
                assertEquals(0, route.weave());
                if (route == leader) {
                    fleets++;
                    assertTrue(routes.length - route.number() + 1 >= 12);
                }
                for (int i = route.formation() - 1; i < route.number() - 1; i++) {
                    var other = routes[i];
                    double separation = route.offset(0).distance(other.offset(0));
                    assertTrue(separation >= 25);
                    assertEquals(separation, route.offset(3600).distance(other.offset(3600)), 1e-7);
                }
            }
        }
        assertTrue(total / 2048.0 > 65);
        assertTrue(fleets > 400 && fleets < 600);
        assertEquals(4, missions.size());
        for (long seed = 2048; seed < 100000 && counts.cardinality() < 100; seed++) {
            counts.set(FleetRoute.plan(seed).length);
        }
        assertEquals(1, counts.nextSetBit(0));
        assertEquals(101, counts.nextClearBit(1));
        assertEquals(100, counts.cardinality());
    }

    @Test
    void showcaseRoutesMatchTheirVelocitiesIncludingWeaveAndFormationOffsets() {
        var routes = FleetRoute.plan(2);
        assertEquals(71, routes.length);
        assertEquals(58, routes[57].formation());
        assertEquals(FleetRoute.Mission.IMPACT, routes[5].mission());
        assertEquals(FleetRoute.Mission.SHUTTLE, routes[16].mission());
        assertTrue(routes[0].avoids());
        assertFalse(routes[1].avoids());
        for (int i = 0; i < 3; i++) assertEquals(FleetRoute.Size.values()[i], routes[i].size());
        for (var route : routes) {
            // Numerically differentiate the actual track in blocks/second, including reverse travel.
            var derivative = route.offset(901).sub(route.offset(899)).mul(10);
            assertTrue(derivative.distance(route.tangent(900)) < 0.0002, route.toString());
            assertTrue(Math.abs(route.offset(900).y) <= 28);
        }
    }

    @Test
    void actualPilotCanSelectAvoidanceOrDirectFlight() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        var program = Files.readString(Path.of("src/main/resources/dev/sableorbits/pilot.lua"));
        var source = """
                local result
                local zero = {x=0,y=0,z=0}
                convoy = {
                    fix=function()
                        return {position=zero, velocity=zero, target=zero, targetVelocity={x=0.5,y=0,z=0},
                                escape={x=0,y=1,z=0}, mass=100}
                    end,
                    burn=function(x,y,z)
                        result={x=x,y=y,z=z}
                        coroutine.yield()
                    end,
                }
                local function pilot(avoid)
                    local gain=1
                    local mission, speed, ports = "orbit", 1, {"earth"}
                """ + program + """
                end
                for _,avoid in ipairs({true,false}) do
                    assert(coroutine.resume(coroutine.create(pilot),avoid))
                    assert(result.x==50 and result.z==0)
                    assert(result.y==(avoid and 128 or 0))
                end
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@test-pilot", lua.globals()));
    }

    @Test
    void shuttleWaitsForArrivalAndReturnsToItsFirstPort() throws Exception {
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        var program = Files.readString(Path.of("src/main/resources/dev/sableorbits/pilot.lua"));
        var source = """
                local avoid, gain, mission, speed, ports, dwell = true, 1, "shuttle", 3, {"earth","mars"}, 1
                local zero = {x=0,y=0,z=0}
                local legs = {"earth orbit", "earth orbit", "mars transfer", "mars transfer",
                              "mars orbit", "mars orbit", "earth transfer"}
                local step = 0
                -- Deliberately irregular scheduling intervals, with arrival on the fourth fix.
                local times = {0, 0.3, 1.1, 1.75, 2, 2.6, 2.8}
                local now = times[1]
                os = {clock=function() return now end}
                convoy = {
                    fix=function(avoid, port, mode, angle)
                        step = step + 1
                        assert(legs[step] == port .. " " .. mode)
                        if step == 5 then assert(math.abs(angle - 1.05) < 1e-8) end
                        if step == 6 then assert(math.abs(angle - 1.17) < 1e-8) end
                        return {number=1, primary=port, size="SCOUT", position=zero, velocity=zero,
                                target={x=step == 3 and 100 or 0,y=0,z=0},
                                targetVelocity=zero, escape=zero, mass=10, angle=1, rate=0.2}
                    end,
                    burn=function(x,y,z)
                        if step == 3 then assert(x == 30) end
                        if step == #legs then coroutine.yield() end
                    end,
                    fuel=function() return {reserve=1} end,
                }
                term = {clear=function() end, setCursorPos=function() end}
                print, sleep = function() end, function() now = times[step+1] end
                local pilot = coroutine.create(function()
                """ + program + """
                end)
                assert(coroutine.resume(pilot))
                assert(step == #legs)
                """;
        var stream = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8));
        LuaThread.runMain(lua, LoadState.load(lua, stream, "@test-shuttle", lua.globals()));
    }
}
