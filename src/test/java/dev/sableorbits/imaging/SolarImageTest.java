package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class SolarImageTest {
    private static final String MODULE = "/data/computercraft/lua/rom/modules/main/orbits/sun.lua";
    private static final double FOV = 60;

    private static CameraFrame.Cube planet(int row, double x, double y, double z, double radius, boolean luminous) {
        return new CameraFrame.Cube(new Vector3d(x,y,z), new Quaterniond(),
                new Vector3d(radius), row, 0, luminous);
    }

    private static CameraFrame.Cube sun(double x, double y, double z, double radius) {
        return planet(0, x, y, z, radius, true);
    }

    private String module() throws Exception {
        try (var stream = getClass().getResourceAsStream(MODULE)) {
            assertNotNull(stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void check(int w, int h, CameraFrame.Band band, List<CameraFrame.Cube> cubes, String assertLua) throws Exception {
        var solar = new Vector3d(0,0,-200);
        var frame = new CameraFrame(band,w,h,FOV,new Vector3d(),new Quaterniond(),solar);
        var image = ImageIO.read(new ByteArrayInputStream(frame.render(cubes).png()));
        byte[] rgb = new byte[w*h*3];
        for (int y=0; y<h; y++) for (int x=0; x<w; x++) {
            int color = image.getRGB(x,y), i=(y*w+x)*3;
            rgb[i]=(byte)(color>>16); rgb[i+1]=(byte)(color>>8); rgb[i+2]=(byte)color;
        }
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        lua.globals().rawset("pixels", ValueFactory.valueOf(rgb));
        var source = """
                local function loadModule()
                """ + module() + """
                end
                local detector = loadModule()
                local width,height,band = %d,%d,"%s"
                local sensor = {}
                local reads = 0
                sensor.photo=function(id)
                    assert(id==17)
                    return {width=width,height=height,horizontalFov=60,band=band,progress=100,tick=331}
                end
                sensor.readPixels=function(id,x,y,w,h)
                    assert(id==17 and x>=0 and y>=0 and w>0 and h>0 and h<=64 and w*h<=4096)
                    assert(x+w<=width and y+h<=height)
                    reads=reads+1
                    local tile={}
                    for row=y,y+h-1 do
                        local i=(row*width+x)*3+1
                        tile[#tile+1]=pixels:sub(i,i+w*3-1)
                    end
                    return table.concat(tile)
                end
                local hit,why=detector.find(sensor,17)
                """.formatted(w,h,band.name().toLowerCase(java.util.Locale.ROOT)) + assertLua;
        LuaThread.runMain(lua, LoadState.load(lua, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
                "@sun-optical", lua.globals()));
    }

    @Test void realSolarSurfaceAndBrightPlanetRemainDistinct() throws Exception {
        check(320,180,CameraFrame.Band.OPTICAL,List.of(sun(27,-8,-200,20), planet(2,-20,0,-100,10,true),
                planet(19,-60,10,-160,12,true)), """
                assert(hit, why)
                assert(hit.confidence=="high" and hit.tick==331 and not hit.clipped, tostring(hit.confidence))
                assert(hit.x>170 and hit.y>90 and hit.ray.x>0.08 and hit.ray.y<0 and hit.ray.z<0)
                assert(math.abs(hit.ray.x^2 + hit.ray.y^2 + hit.ray.z^2-1)<1e-9)
                assert(reads<=30)
                """);
    }

    @Test void opaqueEarthCanFullyOccultTheSun() throws Exception {
        check(320,180,CameraFrame.Band.OPTICAL,List.of(sun(0,0,-200,20),planet(3,0,0,-80,14,false)), """
                assert(not hit and why=="not_detected", tostring(why))
                """);
    }

    @Test void skyAndUniformBrightLampAreNotSolarIdentifications() throws Exception {
        var lamp = new CameraFrame.Cube(new Vector3d(0,0,-5), new Quaterniond(), new Vector3d(2),
                -1,0xffc523,true);
        check(192,108,CameraFrame.Band.OPTICAL,List.of(lamp,planet(2,60,0,-150,18,true)), """
                assert(not hit, tostring(why))
                """);
        check(192,108,CameraFrame.Band.OPTICAL,List.of(), """
                assert(not hit and why=="not_detected", tostring(why))
                """);
    }

    @Test void clippedPhotosphereHasEvidenceButNotAnUnclippedCentre() throws Exception {
        check(320,180,CameraFrame.Band.OPTICAL,List.of(sun(108,0,-200,20)), """
                assert(hit, why)
                assert(hit.clipped and hit.confidence=="limited")
                assert(hit.x>280 and hit.bbox.right==width-.5)
                """);
    }

    @Test void partialOccultationMeasuresOnlyTheVisiblePatch() throws Exception {
        check(320,180,CameraFrame.Band.OPTICAL,List.of(sun(0,0,-200,30),planet(3,-8,0,-90,15,false)), """
                assert(hit, why)
                assert(hit.x>width*.5+15 and hit.ray.x>.05)
                """);
    }

    @Test void unresolvedOrEquallyPlausibleSeparatedPatchesDoNotYieldAnInventedCentre() throws Exception {
        check(160,90,CameraFrame.Band.OPTICAL,List.of(sun(0,0,-500,1)), """
                assert(not hit, tostring(why))
                """);
        // A nearer opaque strip leaves two comparably sized visible solar limbs.
        // They are deliberately not collapsed into a fictitious unobserved centre.
        var strip = new CameraFrame.Cube(new Vector3d(0,0,-100), new Quaterniond(),
                new Vector3d(6,30,1), -1, 0x24262a, false);
        check(320,180,CameraFrame.Band.OPTICAL,List.of(sun(0,0,-200,30),strip), """
                assert(not hit and why=="ambiguous", tostring(why))
                """);
    }

    @Test void otherBandsCannotBeMisinterpretedAsOptical() throws Exception {
        check(128,72,CameraFrame.Band.INFRARED,List.of(sun(0,0,-30,5)), """
                assert(not hit and why=="not_optical" and reads==0)
                """);
    }

    @Test void higherResolutionUsesBoundedPixelSamplingAndTileBoundaries() throws Exception {
        // A very wide test forces a horizontal tile seam and sampleStep > 1.
        check(4128,64,CameraFrame.Band.OPTICAL,List.of(sun(150,0,-300,12)), """
                assert(hit, why)
                assert(hit.sampleStep>1)
                assert(hit.x>3200 and hit.x<4000)
                """);
    }

    @Test void declaredPaletteTracksTheActualShippedOpticalAtlas() throws Exception {
        var colors = new HashSet<Integer>();
        var matcher = Pattern.compile("0x([0-9a-f]{6})").matcher(module());
        while (matcher.find()) colors.add(Integer.parseInt(matcher.group(1),16));
        var path = "/assets/sable_orbits/textures/space/";
        try (var stream = getClass().getResourceAsStream(path+"surfaces.png")) {
            assertNotNull(stream);
            var image = ImageIO.read(stream);
            Set<Integer> actual = new HashSet<>(), other = new HashSet<>();
            int side=image.getWidth()/6;
            for (int y=0;y<image.getHeight();y++) for (int x=0;x<image.getWidth();x++)
                (y<side ? actual : other).add(image.getRGB(x,y)&0xffffff);
            assertEquals(actual,colors);
            for (var target : actual) {
                if (target==0xfffff3) continue;
                for (var candidate : other) assertFalse(canShadeTo(candidate,target),
                        "Distinctive solar color can be produced by a non-solar atlas");
            }
        }
    }

    private static boolean canShadeTo(int color, int target) {
        // CameraFrame applies floor(channel * intensity), 0.25 <= intensity <= 1.
        double low=.25, high=Math.nextUp(1.0);
        for (int shift=0;shift<=16;shift+=8) {
            int c=color>>shift&255, t=target>>shift&255;
            if (c==0) { if (t!=0) return false; }
            else { low=Math.max(low,(double)t/c); high=Math.min(high,(double)(t+1)/c); }
        }
        return low<high;
    }
}
