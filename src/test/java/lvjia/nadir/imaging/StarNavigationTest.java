package lvjia.nadir.imaging;

import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.StarCatalog;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.squiddev.cobalt.ValueFactory.valueOf;

class StarNavigationTest {
    private static final String ROM = "/data/computercraft/lua/rom/";
    private static final Vector3d SUN = new Vector3d(-1074, 198, 377);
    private static final Vector3d POSITION = new Vector3d(-.17, .02, .98).normalize(Celestial.AU).add(SUN);

    private static String resource(String name) throws Exception {
        try (var stream = StarNavigationTest.class.getResourceAsStream(ROM + name)) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static LuaTable measurement(Map<?, ?> fields) {
        var table = new LuaTable();
        fields.forEach((key, value) -> table.rawset((String) key, value instanceof Map<?, ?> m
                ? measurement(m) : valueOf(((Number) value).doubleValue())));
        return table;
    }

    // Give the Lua solver only the PNG region reader, intrinsics, catalogue and
    // sun sensor. Any access to the camera's true pose or current telemetry fails.
    private static Varargs solve(Vector3d position, Quaterniond attitude, boolean lit, List<CameraFrame.Cube> scene) throws Exception {
        var sensor = SatelliteCamera.sunlight(position, attitude, SUN, lit);
        var frame = new CameraFrame(CameraFrame.Band.OPTICAL, 512, 320, 90, position, attitude, SUN,
                CameraFrame.Background.SPACE, sensor, null);
        var photo = frame.render(scene);
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        lua.globals().rawset("sensor", measurement(frame.sunSensor));
        lua.globals().rawset("csv", valueOf(resource("orbits/bsc5.csv")));
        lua.globals().rawset("readPixels", LibFunction.createV((state, args) -> {
            assertEquals(7, args.arg(1).checkInteger());
            return valueOf(PngPixels.read(photo.png(), photo.rowOffsets(), frame.width, frame.height,
                    args.arg(2).checkInteger(), args.arg(3).checkInteger(), args.arg(4).checkInteger(),
                    args.arg(5).checkInteger()));
        }));
        String source = """
                fs = {open=function(path, mode)
                    assert(path=="rom/orbits/bsc5.csv" and mode=="r")
                    return {readLine=csv:gmatch("[^\\n]+"), close=function() end}
                end}
                local function loadModule()
                """ + resource("modules/main/orbits/starnav.lua") + """

                end
                local info = {width=512,height=320,horizontalFov=90,band="optical",tick=375,progress=100,sunSensor=sensor}
                setmetatable(info,{__index=function(_,key) error("Unexpected field "..key) end})
                local camera = {readPixels=readPixels,photo=function(id) assert(id==7) return info end}
                return loadModule().solve(camera,7)
                """;
        var program = LoadState.load(lua, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
                "@starnav", lua.globals());
        return LuaThread.runMain(lua, program);
    }

    private static Vector3d vector(LuaTable fix, String key) throws Exception {
        var v = fix.rawget(key).checkTable();
        return new Vector3d(v.rawget("x").checkDouble(), v.rawget("y").checkDouble(), v.rawget("z").checkDouble());
    }

    @Test void catalogueIsJ2000AndOrderedByVisualMagnitude() {
        var stars = StarCatalog.STARS;
        assertEquals(9096, stars.size());
        assertEquals(stars.size(), stars.stream().map(StarCatalog.Star::hr).distinct().count());
        var sirius = stars.getFirst();
        assertEquals(2491, sirius.hr());
        assertEquals(-1.46, sirius.magnitude());
        var equatorial = new Vector3d(sirius.x(), sirius.y(), sirius.z()).rotateX(-Math.toRadians(23.43929111));
        assertEquals(101.2871, Math.toDegrees(Math.atan2(equatorial.z, equatorial.x)), 1e-5);
        assertEquals(-16.7161, Math.toDegrees(Math.asin(equatorial.y)), 1e-5);
        double previous = -2;
        for (var star : stars) {
            assertEquals(1, Vector3d.lengthSquared(star.x(), star.y(), star.z()), 1e-12);
            assertTrue(star.magnitude() >= previous);
            previous = star.magnitude();
        }
    }

    @Test void blindFixFromRolledOpticalStarFieldsAndOffAxisSun() throws Exception {
        for (int i : new int[]{0, 1, 2, 3, 4, 5, 6, 7, 38}) {
            var attitude = new Quaterniond().rotationYXZ(i * 1.7, i * .71, i * .43);
            double au = i == 1 ? .39 : i == 2 ? 5.2 : 1;
            var position = new Vector3d(POSITION).sub(SUN).mul(au).add(SUN);
            var result = solve(position, attitude, true, List.of());
            assertFalse(result.first().isNil(), "View " + i + ": " + result.arg(2));
            var fix = result.first().checkTable();
            assertEquals(375, fix.rawget("tick").checkInteger());
            assertEquals(au * Celestial.AU, fix.rawget("distance").checkDouble(), 1e-7);
            assertTrue(fix.rawget("rmsArcsec").checkDouble() < 12);
            double error = position.distance(vector(fix, "position"));
            assertTrue(error < 5 * au, "Position error " + error);
            assertTrue(attitude.transform(new Vector3d(0, 0, -1)).angle(vector(fix, "forward")) < .00006);
            assertTrue(attitude.transform(new Vector3d(0, 1, 0)).angle(vector(fix, "up")) < .00006);
        }
    }

    @Test void eclipseStillAllowsAttitudeAndCoveredLensPreventsFix() throws Exception {
        var attitude = new Quaterniond().rotateZ(.45);
        var dark = solve(POSITION, attitude, false, List.of());
        var fix = dark.first().checkTable();
        assertEquals("no_sun", dark.arg(2).checkString());
        assertTrue(fix.rawget("position").isNil());
        assertTrue(vector(fix, "forward").angle(new Vector3d(0, 0, -1)) < .00006);
        var wall = new CameraFrame.Cube(new Vector3d(POSITION).add(0, 0, -3), new Quaterniond(),
                new Vector3d(8, 8, .5), -1, 0x555555, false);
        var blocked = solve(POSITION, attitude, true, List.of(wall));
        assertTrue(blocked.first().isNil());
        assertEquals("too_few_stars", blocked.arg(2).checkString());
    }
}
