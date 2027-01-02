package lvjia.nadir.planetqa;

import lvjia.nadir.Nadir;
import lvjia.nadir.validation.motion.SnowballSceneClient;
import lvjia.nadir.world.PlanetAtlas;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.io.IOException;

import static lvjia.nadir.planetqa.SnowballInputServer.*;

/** Wait for the real moving range to enter the recorded regression condition, without
 * changing section compilation, level visibility, the view frustum or projectile travel. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class SnowballWindow {
    private static final boolean OBSERVER="observer".equals(System.getenv("NADIR_QA_ROLE"));
    private static int start=-1,last=-100,stable;
    private static boolean done;
    @SubscribeEvent public static void sample(RenderFrameEvent.Post event) throws IOException {
        if(done||!OBSERVER||!STANDALONE||!PLANET||read("snowball-aimed.txt").isEmpty())return;
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null||mc.level==null)return;
        if(start<0)start=p.tickCount;
        var actor=mc.level.players().stream().filter(q->q!=p&&q.getGameProfile().getName().equals("NadirActor")).findFirst().orElse(null);
        if(actor==null)return;
        var ground=PlanetAtlas.near(actor);var direction=SnowballSceneClient.launchDirection(p);var target=SnowballSceneClient.flightView(p);
        if(ground==null||direction==null||target==null)return;
        var n=ground.worldUp();var origin=actor.getEyePosition().subtract(new Vec3(n.x,n.y,n.z).scale(.1));
        var cam=mc.gameRenderer.getMainCamera();
        double alignment=target.subtract(cam.getPosition()).normalize().dot(new Vec3(cam.getLookVector()));
        int unavailable=0;
        for(int r=3;r<=12;r++) {
            var cell=BlockPos.containing(origin.add(direction.scale(r)));
            if(!mc.level.isOutsideBuildHeight(cell)&&!mc.levelRenderer.isSectionCompiled(cell))unavailable++;
        }
        int age=p.tickCount-start;
        String state="waitTicks="+age+" unavailableSamples="+unavailable+"/10 observerAim="+alignment+" actualWorldOrigin="+origin;
        if(age-last>=100){write("snowball-window-progress.txt",state);last=age;}
        if(age>3600){write("snowball-window.txt","FAIL no natural physical-section gap: "+state);done=true;return;}
        if(unavailable!=10||alignment<.99){stable=0;return;}
        if(++stable<2)return;
        write("snowball-window.txt","PASS observed native uncompiled backing in the expected path, without changing world or meshes: "+state);
        done=true;
    }
}
