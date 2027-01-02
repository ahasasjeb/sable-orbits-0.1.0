package lvjia.nadir.cameracheck;

import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.PlanetTravel;
import net.minecraft.core.Direction;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/** Only in the disposable graphical fixture's source set. */
@EventBusSubscriber(modid = Nadir.ID)
public final class CameraLanding {
    static final boolean EXTRA="1".equals(System.getenv("NADIR_QA_F5_EXTRA"));
    static final boolean RUN=EXTRA || "camera".equals(System.getenv("NADIR_QA_CASE"));
    static boolean priorDone(Path dir) throws java.io.IOException {
        if(!EXTRA)return true;
        var gait=dir.resolve("qa-result.txt");
        if(!Files.isRegularFile(gait) || !Files.readString(gait).startsWith("PASS"))return false;
        return !"1".equals(System.getenv("NADIR_QA_THROW_TEST"))
                || Files.isRegularFile(dir.resolve("snowball-launch.txt")) && Files.isRegularFile(dir.resolve("snowball-peer.txt"));
    }
    static String resultFile(){return EXTRA?"camera-extra.txt":"qa-result.txt";}
    private static boolean placed;
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) throws Exception {
        if (placed || !RUN
                || !"planetary".equals(System.getenv("NADIR_QA_WORLD"))) return;
        var actor=e.getServer().getPlayerList().getPlayerByName("NadirActor");
        if (actor == null || actor.tickCount<55 || !priorDone(Path.of(System.getenv("NADIR_QA_DIR")))) return;
        if ("server".equals(System.getenv("NADIR_QA_ROLE")) && PlanetTravel.land(actor, Celestial.EARTH, Direction.EAST)) {
            placed=true;
            Files.writeString(Path.of(System.getenv("NADIR_QA_DIR"), "camera-landed.txt"),"earth east");
        }
    }
}
