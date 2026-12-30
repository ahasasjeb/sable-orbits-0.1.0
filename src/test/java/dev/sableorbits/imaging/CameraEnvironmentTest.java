package dev.sableorbits.imaging;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class CameraEnvironmentTest {
    private static final CameraFrame.Background DAY =
            new CameraFrame.Background(false,0x78a7ff,0xbad3f1,0x7188aa,.35,.65,true);
    private static final CameraFrame.Background NIGHT =
            new CameraFrame.Background(false,0x0a1020,0x171e2b,0x0d1018,.1,0,true);

    private static CameraFrame frame(CameraFrame.Background environment, Quaterniond orientation, Vector3d light) {
        return new CameraFrame(CameraFrame.Band.OPTICAL,96,64,60,new Vector3d(),orientation,light,environment);
    }
    private static int center(CameraFrame frame, List<CameraFrame.Cube> cubes) throws Exception {
        var image = ImageIO.read(new ByteArrayInputStream(frame.render(cubes).png()));
        return image.getRGB(image.getWidth()/2,image.getHeight()/2)&0xffffff;
    }

    @Test void customSpaceSkyAndLightingRemainByteIdenticalThroughLegacyOverload() throws Exception {
        var q = new Quaterniond().rotateY(.45);
        var light = new Vector3d(3,2,-10);
        var cubes = List.of(new CameraFrame.Cube(new Vector3d(0,0,-12),new Quaterniond(),
                new Vector3d(3),0,0,true));
        var former = new CameraFrame(CameraFrame.Band.OPTICAL,96,64,60,new Vector3d(),q,light);
        assertArrayEquals(former.render(cubes).png(),frame(CameraFrame.Background.SPACE,q,light).render(cubes).png());
    }

    @Test void ordinaryDayNightAndNoSkyProduceTheirOwnRenderedBackground() throws Exception {
        var q = new Quaterniond();
        int day = center(frame(DAY,q,new Vector3d(0,1e8,0)),List.of());
        int night = center(frame(NIGHT,q,new Vector3d(0,-1e8,0)),List.of());
        var enclosed = new CameraFrame.Background(false,0x381008,0x381008,0x381008,.28,0,false);
        assertTrue((day>>16&255)>(night>>16&255)*4);
        assertNotEquals(day,center(frame(CameraFrame.Background.SPACE,q,new Vector3d(0,1e8,0)),List.of()));
        assertEquals(0x381008,center(frame(enclosed,q,new Vector3d()),List.of()));
        // Looking up at vanilla noon sees its own plain bright disc, not a solar atlas.
        assertEquals(0xfff5d8,center(frame(DAY,new Quaterniond().rotateX(Math.PI/2),
                new Vector3d(0,1e8,0)),List.of()));
    }

    @Test void ordinaryTerrainIsDimmerAtNightAndLampsStayBright() throws Exception {
        var rock = new CameraFrame.Cube(new Vector3d(0,0,-5),new Quaterniond(),
                new Vector3d(2),-1,0x808080,false);
        var lamp = new CameraFrame.Cube(new Vector3d(0,0,-5),new Quaterniond(),
                new Vector3d(2),-1,0x808080,true);
        var q = new Quaterniond();
        assertEquals(0x808080,center(frame(DAY,q,new Vector3d(0,0,1e8)),List.of(rock)));
        assertEquals(0x0c0c0c,center(frame(NIGHT,q,new Vector3d(0,-1e8,0)),List.of(rock)));
        assertEquals(0x808080,center(frame(NIGHT,q,new Vector3d(0,-1e8,0)),List.of(lamp)));
    }
}
