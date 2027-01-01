package lvjia.nadir.world.weather;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static lvjia.nadir.world.weather.PlanetWeather.Precipitation;
import static org.junit.jupiter.api.Assertions.*;

class PrecipitationFieldTest {
    @Test
    void fallingInBodyFrameTracksEachSpinningFaceAndStopsAtRoofAndCloudTop() {
        Quaterniond spin = new Quaterniond().rotationXYZ(.7, -.4, 1.2);
        for (var f : SurfaceFrame.values()) {
            var field = new PrecipitationField(List.of(new PrecipitationField.Line(
                    f, 0, 0, 12.4, 17.2, .23, Precipitation.RAIN, 1)));
            var eye = axis(f.up).mul(15);
            var begin = drops(field, eye, 0);
            var end = drops(field, eye, .5);
            var a = begin.stream().filter(v -> v.length() > 14 && v.length() < 16).findFirst().orElseThrow();
            var b = end.stream().filter(v -> v.length() > 14 && v.length() < 16).findFirst().orElseThrow();
            var motion = spin.transform(b.sub(a));
            assertEquals(0, motion.distance(spin.transform(axis(f.up)).mul(-.43 * .5)), 1e-8);
            int[] count = {0};
            for (int t = 0; t < 32; t++) {
                field.visit(eye, t, (kind,x,y,z,up,width,length,alpha) -> {
                    assertEquals(f.up, up);
                    double radius = axis(up).dot(x,y,z);
                    assertTrue(radius-length >= 12.4-1e-10 && radius+length <= 17.2+1e-10);
                    assertTrue(width > 0 && length > 0 && alpha > 0);
                    count[0]++;
                });
            }
            assertTrue(count[0] > 32);
            assertTrue(drops(field, axis(f.up).mul(5), 0).isEmpty(), "roof more than an effect radius above camera");
        }
    }

    @Test
    void capturedPositionsRepeatAtTheShutterAndSnowFallsMoreSlowly() {
        var f = SurfaceFrame.TOP;
        for (var kind : List.of(Precipitation.RAIN, Precipitation.SNOW, Precipitation.METHANE)) {
            var field = new PrecipitationField(List.of(new PrecipitationField.Line(f, 0, 0, 8, 28, .7, kind, .8f)));
            var eye = new Vector3d(0,18,0);
            assertEquals(drops(field,eye,15.5), drops(field,eye,15.5));
            var a = drops(field,eye,0); var b = drops(field,eye,.5);
            double before = a.stream().filter(v -> v.y > 17 && v.y < 20).findFirst().orElseThrow().y;
            double after = b.stream().filter(v -> v.y > 17 && v.y < 20).findFirst().orElseThrow().y;
            assertEquals(kind == Precipitation.SNOW ? .057 * .5 : .43 * .5, before-after, 1e-8);
        }
    }
    private static List<Vector3d> drops(PrecipitationField field, Vector3d eye, double time) {
        var values = new ArrayList<Vector3d>();
        field.visit(eye,time,(kind,x,y,z,up,width,length,alpha) -> values.add(new Vector3d(x,y,z)));
        return values;
    }
    private static Vector3d axis(Direction d) { return new Vector3d(d.getStepX(),d.getStepY(),d.getStepZ()); }
}
