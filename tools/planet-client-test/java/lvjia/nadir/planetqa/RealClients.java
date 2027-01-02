package lvjia.nadir.planetqa;

import lvjia.nadir.Nadir;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.opengl.GL11;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes one readiness receipt per real client, only after entering and ticking in a multiplayer world. */
@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
public final class RealClients {
    private static boolean done;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        String dir=System.getenv("NADIR_QA_DIR"), role=System.getenv("NADIR_QA_ROLE");
        Minecraft mc=Minecraft.getInstance();
        if(done || dir==null || role==null || mc.player==null || mc.level==null || mc.player.tickCount<10 || mc.hasSingleplayerServer()) return;
        done=true;
        try {
            Files.writeString(Path.of(dir, "ready-"+role+".txt"), mc.player.getGameProfile().getName()+" "+mc.level.dimension().location()
                +" GL="+GL11.glGetString(GL11.GL_VERSION)+" renderer="+GL11.glGetString(GL11.GL_RENDERER));
        } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
    }
}
