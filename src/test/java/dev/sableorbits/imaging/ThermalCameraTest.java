package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ThermalCameraTest {
    private static CameraFrame.Cube surface(double z, float thermal, boolean luminous, float opacity, int mask) {
        return new CameraFrame.Cube(new Vector3d(0,0,z),new Quaterniond(),new Vector3d(1),
                -1,0xa9a9a9,luminous,opacity,mask,thermal);
    }
    private static byte[] render(CameraFrame.Band band, Vector3d light, CameraFrame.Background background,
                                 CameraFrame.Cube... cubes) throws Exception {
        return new CameraFrame(band,65,65,60,new Vector3d(),new Quaterniond(),light,background)
                .render(List.of(cubes)).png();
    }
    private static int center(byte[] png) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(png)).getRGB(32,32)&0xffffff;
    }
    private static int red(int color) { return color>>16&255; }
    private static int green(int color) { return color>>8&255; }
    private static int blue(int color) { return color&255; }

    @Test void eachPositiveLightLevelRaisesAnIndependentInfraredSignal() throws Exception {
        for (var light : List.of(new Vector3d(0,0,100),new Vector3d(0,0,-100))) {
            int previous = center(render(CameraFrame.Band.INFRARED,light,CameraFrame.Background.SPACE,
                    surface(-5,0,false,1,CameraFrame.ALL_FACES)));
            for (int i=1;i<=15;i++) {
                int actual = center(render(CameraFrame.Band.INFRARED,light,CameraFrame.Background.SPACE,
                        surface(-5,i/15f,false,1,CameraFrame.ALL_FACES)));
                assertTrue(red(actual)>=red(previous));
                assertTrue(green(actual)>=green(previous));
                assertTrue(blue(actual)>blue(previous),"Light level "+i+" must produce a distinct heat signal");
                previous = actual;
            }
            assertEquals(0xffffff,previous);
        }
    }

    @Test void activeThermalFaceNeverBecomesAnOpticalOrUvStar() throws Exception {
        var idle = surface(-5,0,false,1,1);
        var active = surface(-5,1,false,1,1);
        var light = new Vector3d(0,0,-100);
        for (var band : List.of(CameraFrame.Band.OPTICAL,CameraFrame.Band.ULTRAVIOLET,CameraFrame.Band.DEPTH))
            assertArrayEquals(render(band,light,CameraFrame.Background.SPACE,idle),
                    render(band,light,CameraFrame.Background.SPACE,active),band.name());
        assertNotEquals(center(render(CameraFrame.Band.INFRARED,light,CameraFrame.Background.SPACE,idle)),0xffffff);
        assertEquals(0xffffff,center(render(CameraFrame.Band.INFRARED,light,CameraFrame.Background.SPACE,active)));
        // Previous callers describing an actual star/emitter still give full IR.
        var sun = new CameraFrame.Cube(new Vector3d(0,0,-5),new Quaterniond(),new Vector3d(1),0,0,true);
        assertEquals(0xffffff,center(render(CameraFrame.Band.INFRARED,light,CameraFrame.Background.SPACE,sun)));
    }

    @Test void hotSurfaceIsStillOccludedAndCompositedLikeAnyOtherSurface() throws Exception {
        var cover = surface(-3,0,false,1,1);
        var glass = surface(-3,0,false,.5f,1);
        var hot = surface(-8,1,false,1,1);
        var light = new Vector3d(0,0,-100);
        var bg = CameraFrame.Background.SPACE;
        int cold = center(render(CameraFrame.Band.INFRARED,light,bg,cover));
        assertEquals(cold,center(render(CameraFrame.Band.INFRARED,light,bg,hot,cover)));
        int mix = center(render(CameraFrame.Band.INFRARED,light,bg,hot,glass));
        assertEquals(Math.round((red(cold)+255)/2f),red(mix));
        assertEquals(Math.round((green(cold)+255)/2f),green(mix));
        assertEquals(Math.round((blue(cold)+255)/2f),blue(mix));
        assertArrayEquals(render(CameraFrame.Band.DEPTH,light,bg,cover),
                render(CameraFrame.Band.DEPTH,light,bg,hot,glass));
    }

    @Test void ordinaryWorldWeatherReducesReflectedHeatingButNotEmission() throws Exception {
        var day = new CameraFrame.Background(false,0,0,0,.35,.65,true);
        var storm = new CameraFrame.Background(false,0,0,0,.1,0,false);
        var light = new Vector3d(0,0,100);
        var material = surface(-5,0,false,1,1);
        assertTrue(green(center(render(CameraFrame.Band.INFRARED,light,day,material))) >
                green(center(render(CameraFrame.Band.INFRARED,light,storm,material))));
        var active = surface(-5,1,false,1,1);
        assertEquals(0xffffff,center(render(CameraFrame.Band.INFRARED,light,storm,active)));
        assertEquals(0xffffff,center(render(CameraFrame.Band.INFRARED,light,day,active)));
    }
}
