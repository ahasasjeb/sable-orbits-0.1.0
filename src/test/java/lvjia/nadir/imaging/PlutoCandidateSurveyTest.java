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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class PlutoCandidateSurveyTest {
    private static final String MODULE = "/data/computercraft/lua/rom/modules/main/orbits/pluto_candidates.lua";
    private static final int SIZE = 192;

    private static String resource(String name) throws IOException {
        try (var in = PlutoCandidateSurveyTest.class.getResourceAsStream(name)) {
            assertNotNull(in, name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void lua(String spec, byte[] rgb) throws Exception {
        var vm = new LuaState();
        CoreLibraries.standardGlobals(vm);
        if (rgb != null) vm.globals().rawset("raw", ValueFactory.valueOf(rgb));
        String source = "local candidates=(function()\n" + resource(MODULE) + "\nend)()\n" + spec;
        try (var in = new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))) {
            LuaThread.runMain(vm, LoadState.load(vm, in, "@pluto-orbital-candidates", vm.globals()));
        }
    }

    @Test void queueFiltersStaleShotsDeduplicatesAndStaysBounded() throws Exception {
        lua(resource("/pluto-candidate-queue-spec.lua"), null);
    }

    @Test void actualOpticalPixelsCanRegisterTwoSeparateWeakTasks() throws Exception {
        var cubes = new ArrayList<CameraFrame.Cube>();
        var pose = new Quaterniond().rotateZ(.4).rotateY(.68);
        for (int side : new int[]{-1,1}) {
            for (int y=-2; y<=2; y++) for (int x=-2; x<=2; x++) {
                if (x!=0 && y!=0 || side==1 && x==2) continue; // Second marker is missing its arm tip.
                cubes.add(new CameraFrame.Cube(pose.transform(new Vector3d(x,y,0)).add(5*side,0,-70),
                        new Quaterniond(pose), new Vector3d(.5), -1,
                        side<0 ? MapColor.DIAMOND.col : MapColor.COLOR_BLUE.col, false));
            }
        }
        String check = """
                local camera = {photo=function() return {tick=31,width=192,height=192,band="optical",progress=100} end}
                local calls=0
                camera.readPixels=function(id,x,y,w,h)
                    assert(id==9 and x==0 and w==192 and w*h<=4096 and h<=64)
                    calls=calls+1
                    return raw:sub(3*y*w+1,3*(y+h)*w)
                end
                local hits,why=candidates.observe(camera,9)
                assert(calls==10)
                """;
        lua(check + """
                assert(#hits==2,why or #hits)
                local materials={}
                for _,h in ipairs(hits) do
                    assert(h.tick==31 and h.id==9 and h.score>0 and h.score<=1 and not h.confidence)
                    materials[h.material]=h
                end
                assert(materials.diamond.x<96 and materials.blue_wool.x>96)
                """, render(cubes));
        lua(check + "assert(#hits==0 and why=='not_detected')", render(List.of()));
    }

    private static byte[] render(List<CameraFrame.Cube> cubes) throws Exception {
        var frame = new CameraFrame(CameraFrame.Band.OPTICAL,SIZE,SIZE,34,new Vector3d(),
                new Quaterniond(),new Vector3d(20,10,950));
        var img = ImageIO.read(new ByteArrayInputStream(frame.render(cubes).png()));
        var pixels = new byte[SIZE*SIZE*3];
        for (int i=0; i<SIZE*SIZE; i++) {
            int c=img.getRGB(i%SIZE,i/SIZE);
            pixels[i*3]=(byte)(c>>16); pixels[i*3+1]=(byte)(c>>8); pixels[i*3+2]=(byte)c;
        }
        return pixels;
    }
}
