package lvjia.nadir.imaging;

import net.minecraft.world.level.material.MapColor;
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
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.*;

class PlutoMarkerImageTest {
    private static final String MODULE = "/data/computercraft/lua/rom/modules/main/orbits/pluto_marker.lua";
    private static final int W = 192, H = 160;
    private static final double FOV = 56;
    private static final int DIAMOND = MapColor.DIAMOND.col, BLUE = MapColor.COLOR_BLUE.col;
    private static final BiPredicate<Integer,Integer> CROSS = (x,y) -> x == 0 && Math.abs(y) <= 2
            || y == 0 && Math.abs(x) <= 2;

    // Nine genuine voxel-sized cubes in a 7x7 contrasting surface, transformed together.
    // CameraFrame is production software rasterisation, not a generated/hardcoded pixel mask.
    private static void face(List<CameraFrame.Cube> cubes, int material, Vector3d centre, Quaterniond pose,
                             BiPredicate<Integer,Integer> shape) {
        for (int y = -3; y <= 3; y++) for (int x = -3; x <= 3; x++) {
            int colour = shape.test(x, y) ? material : 0x938881;
            cubes.add(new CameraFrame.Cube(pose.transform(new Vector3d(x, y, -.5)).add(centre),
                    new Quaterniond(pose), new Vector3d(.5), -1, colour, false));
        }
    }

    private static void measure(List<CameraFrame.Cube> cubes, Vector3d sun, String assertion) throws Exception {
        var exposure = new CameraFrame(CameraFrame.Band.OPTICAL, W, H, FOV, new Vector3d(), new Quaterniond(), sun);
        var image = ImageIO.read(new ByteArrayInputStream(exposure.render(cubes).png()));
        var rgb = new byte[W*H*3];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int pixel = image.getRGB(x, y), i = (y*W+x)*3;
            rgb[i] = (byte)(pixel >> 16); rgb[i+1] = (byte)(pixel >> 8); rgb[i+2] = (byte)pixel;
        }
        String module;
        try (var in = PlutoMarkerImageTest.class.getResourceAsStream(MODULE)) {
            assertNotNull(in);
            module = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var lua = new LuaState();
        CoreLibraries.standardGlobals(lua);
        lua.globals().rawset("raw", ValueFactory.valueOf(rgb));
        String script = "local function module()\n" + module + "\nend\nlocal m=module()\n" + """
                local w,h=%d,%d
                local calls=0
                local camera={}
                camera.photo=function(id)
                    assert(id==7)
                    return {width=w,height=h,tick=391,progress=100,band='optical'}
                end
                camera.readPixels=function(id,x,y,sw,sh)
                    assert(id==7 and x>=0 and y>=0 and sw>0 and sh>0 and x+sw<=w and y+sh<=h)
                    assert(sw*sh<=4096 and sh<=64)
                    local rows={}
                    for j=y,y+sh-1 do
                        local i=(j*w+x)*3
                        rows[#rows+1]=raw:sub(i+1,i+sw*3)
                    end
                    calls=calls+1
                    return table.concat(rows)
                end
                local hit,why=m.find(camera,7)
                assert(calls<=10)
                """.formatted(W,H) + assertion;
        LuaThread.runMain(lua, LoadState.load(lua, new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)),
                "@pluto-marker-survey", lua.globals()));
    }

    @Test void actualMapPaletteAndNineBlockCrossAcrossAttitudes() throws Exception {
        assertEquals(0x5cdbd5, DIAMOND);
        assertEquals(0x334cb2, BLUE);
        for(int i = 0; i < 5; i++) {
            int material = i%2 == 0 ? DIAMOND : BLUE;
            var pose = new Quaterniond().rotateZ(Math.toRadians(i*17)).rotateX(Math.toRadians(i*8));
            var surface = new ArrayList<CameraFrame.Cube>();
            face(surface, material, new Vector3d(1.2,-.65,-28), pose, CROSS);
            measure(surface, i == 4 ? new Vector3d(0,0,-1000) : new Vector3d(25,18,900), """
                    assert(hit,why)
                    assert(hit.tick==391 and hit.confidence=='high' and hit.material=='%s')
                    assert(math.abs(hit.x-103.74)<2 and math.abs(hit.y-84.19)<2,
                            'unexpected centre '..hit.x..','..hit.y)
                    """.formatted(material==DIAMOND?"diamond":"blue_wool"));
        }
    }

    @Test void lengthThresholdRequiresTwoBlocksOnEachSide() throws Exception {
        for(var shape: List.<BiPredicate<Integer,Integer>>of(
                (x,y)->(x==0 || y==0) && Math.abs(x)<=1 && Math.abs(y)<=1,
                (x,y)->CROSS.test(x,y) && !(x==2 && y==0),
                (x,y)->Math.abs(x)<=2 && Math.abs(y)<=2, (x,y)->x==0,
                (x,y)->CROSS.test(x,y) && y>=0)) {
            var surface = new ArrayList<CameraFrame.Cube>();
            face(surface, BLUE, new Vector3d(.3,-.4,-27),new Quaterniond().rotateZ(.37).rotateY(.3),shape);
            measure(surface,new Vector3d(10,100,700),"assert(not hit,hit and hit.score)");
        }
        var longer = new ArrayList<CameraFrame.Cube>();
        face(longer, BLUE, new Vector3d(.3,-.4,-27),new Quaterniond().rotateZ(.37),
                (x,y)->x==0 || y==0);
        measure(longer,new Vector3d(10,100,700),"assert(hit and hit.material=='blue_wool',why)");
    }

    @Test void ambiguityClippingWrongColourAndForegroundAreNotUsableSurveys() throws Exception {
        var scene = new ArrayList<CameraFrame.Cube>();
        face(scene, DIAMOND, new Vector3d(-5,0,-27),new Quaterniond(),CROSS);
        face(scene, BLUE, new Vector3d(5,0,-27),new Quaterniond().rotateZ(.4),CROSS);
        measure(scene,new Vector3d(0,0,1000),"assert(not hit and why=='ambiguous',why)");
        scene.clear();
        face(scene, DIAMOND, new Vector3d(15,0,-27),new Quaterniond(),CROSS);
        measure(scene,new Vector3d(0,0,1000),"assert(not hit)");
        scene.clear();
        face(scene, 0x63c8c7,new Vector3d(0,0,-27),new Quaterniond(),CROSS);
        measure(scene,new Vector3d(0,0,1000),"assert(not hit)");
        scene.clear();
        face(scene, BLUE, new Vector3d(0,0,-27),new Quaterniond(),CROSS);
        scene.add(new CameraFrame.Cube(new Vector3d(0,0,-10), new Quaterniond(), new Vector3d(2),-1,0x666666,false));
        measure(scene,new Vector3d(0,0,1000),"assert(not hit)");
    }
}
