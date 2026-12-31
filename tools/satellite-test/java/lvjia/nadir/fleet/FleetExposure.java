package lvjia.nadir.fleet;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.imaging.Camera;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.imaging.scene.CameraPose;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/** An optional observation rig. Nothing is added to the vessel or to the release. */
final class FleetExposure {
    static void ifRequested(GameTestHelper h, ServerLevel space, ServerSubLevelContainer container,
                            SolarSystem solar, ServerSubLevel ship, FleetRoute route) {
        String directory = System.getenv("NADIR_FLEET_PHOTOS");
        if (directory == null || directory.isBlank()) return;
        h.runAfterDelay(24L + 12L * route.number(), () -> {
            // A real ship, actual pose and actual solar illumination; never move a craft for a picture.
            var subject = Nadir.center(ship);
            var rotation = ship.logicalPose().orientation();
            var sun = solar.sun(container);
            var light = sun == null ? new Vector3d(1,1,-1) :
                    rotation.transformInverse(Nadir.center(sun).sub(subject));
            var offset = new Vector3d(Math.copySign(0.82, light.x), 0.62, Math.copySign(1.05, light.z));
            offset.normalize(10.0 + 3.0 * route.size().halfLength);
            var eye = rotation.transform(offset).add(subject);
            var up = rotation.transform(new Vector3d(0,1,0));
            var view = new Quaterniond().lookAlong(subject.sub(eye, new Vector3d()).normalize(), up).conjugate();
            var rig = new Camera();
            long tick = space.getGameTime();
            var pose = new CameraPose(eye, view, OrbitalSpace.active(ship));
            int id = rig.capture(space, pose, CameraFrame.Band.OPTICAL, 640, 400, 46);
            h.assertTrue(rig.status(id).get("tick").equals(tick), "Exterior shutter retimed");
            System.out.println("FLEET_EXPOSURE " + route.size() + " ship=" + ship.getUniqueId() + " tick=" + tick
                    + " eye=" + eye + " subject=" + subject + " sun=" + light);
            writeWhenReady(h, Path.of(directory), route.size(), rig, id, tick, 36);
        });
    }

    private static void writeWhenReady(GameTestHelper h, Path directory, FleetRoute.Size size,
                                       Camera rig, int id, long tick, int retries) {
        h.runAfterDelay(7, () -> {
            if (rig.pending(id) && retries > 0) {
                writeWhenReady(h, directory, size, rig, id, tick, retries - 1);
                return;
            }
            var status = rig.status(id);
            h.assertTrue(status.get("stage").equals("ready"), "Exterior shutter failed " + size);
            int chunks = (int) status.get("chunks");
            try {
                var bytes = new ByteArrayOutputStream((int) status.get("bytes"));
                for (int i = 1; i <= chunks; i++) bytes.write(rig.read(id, i));
                byte[] png = bytes.toByteArray();
                var image = ImageIO.read(new ByteArrayInputStream(png));
                h.assertTrue(image != null && image.getWidth() == 640 && image.getHeight() == 400, "Invalid fleet PNG");
                Files.createDirectories(directory);
                Path file = Files.createTempFile(directory,
                        "nadir-" + size.name().toLowerCase(Locale.ROOT) + "-" + tick + "-", ".png");
                Files.write(file, png, StandardOpenOption.WRITE);
                System.out.println("FLEET_PNG " + size + " tick=" + tick + " bytes=" + png.length + " path=" + file);
            } catch (IOException e) {
                throw new IllegalStateException("Cannot archive exterior exposure", e);
            } finally {
                rig.discard();
            }
        });
    }

    private FleetExposure() {}
}
