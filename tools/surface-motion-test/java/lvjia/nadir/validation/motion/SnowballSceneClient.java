package lvjia.nadir.validation.motion;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Vector3d;

import java.io.IOException;

/** Separate static firing-range readiness. Never replaces any motion/F5 assertion. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class SnowballSceneClient {
    private static final boolean ACTOR="actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static final String ROLE=ACTOR?"actor":"observer";
    private static final String RECEIPT="snowball-"+ROLE+"-scene.txt";
    // A freshly joined software renderer can spend over two minutes on its initial
    // plot upload. This is a setup timeout only, not an entity lifetime or draw grace.
    private static final int STARTUP_TICKS=20*300;
    private static MotionRun.Runway runway;
    private static boolean joined,terrain,done;
    private static int start=-1, steady, firstTick=-1, sampled=-1, lastProgress=-200;
    private static String last="awaiting the actual firing range";

    private static void aim(Player p,Vec3 d) {
        p.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
        p.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) {
        if(!MotionRun.SNOWBALL||done)return;
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null||mc.level==null)return;
        if(!joined){
            joined=true;mc.options.pauseOnLostFocus=false;
            MotionRun.write(ROLE+"-joined","ready");
        }
        if(runway==null)runway=MotionRun.Runway.decode(MotionRun.read("motion-track"));
        if(runway==null)return;
        if(start<0)start=p.tickCount;
        int elapsed=p.tickCount-start;
        if(elapsed-lastProgress>=200) {
            lastProgress=elapsed;
            MotionRun.write("snowball-"+ROLE+"-startup.txt","tick="+elapsed+"/"+STARTUP_TICKS+" "+last);
        }
        if(elapsed>STARTUP_TICKS) {
            MotionRun.write(RECEIPT,"FAIL "+ROLE+" firing scene: "+last);done=true;return;
        }
        if(!runway.installed(mc.level))return;
        if(mc.screen!=null||mc.getOverlay()!=null)return;
        if(!terrain){terrain=true;MotionRun.write(ROLE+"-terrain","firing-range blocks received");}
        mc.options.setCameraType(CameraType.FIRST_PERSON);
    }
    private static boolean section(Minecraft mc,ClientSubLevel planet,BlockPos p) {
        if(planet==null)return mc.levelRenderer.isSectionCompiled(p);
        var data=planet.getRenderData();
        var s=SectionPos.of(p);
        return data!=null&&data.isSectionCompiled(s.x(),s.y(),s.z());
    }
    private static Vector3d foot(Player p,ClientSubLevel b) {
        var foot=new Vector3d(p.getX(),p.getY()+SurfaceWalker.RADIUS,p.getZ());
        return b==null?foot:b.logicalPose().transformPositionInverse(foot);
    }
    private static double padError(Player p,ClientSubLevel b,BlockPos pad) {
        var expected=new Vector3d(pad.getX()+.5,pad.getY()+.5,pad.getZ()+.5).fma(.5+SurfaceWalker.RADIUS,MotionRun.axis(runway.normal()));
        return foot(p,b).distance(expected);
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post e) throws IOException {
        if(!MotionRun.SNOWBALL||done||runway==null||MotionRun.read("motion-start").isEmpty())return;
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null||mc.level==null||mc.screen!=null||mc.getOverlay()!=null)return;
        var peer=mc.level.players().stream().filter(q->q!=p && q.getGameProfile().getName().equals(ACTOR?"NadirObserver":"NadirActor")).findFirst().orElse(null);
        var atlas=PlanetAtlas.near(p);var peerAtlas=peer==null?null:PlanetAtlas.near(peer);
        ClientSubLevel plot=null;
        if(MotionRun.PLANET){
            if(atlas==null||!(atlas.body() instanceof ClientSubLevel body)||peerAtlas==null||peerAtlas.body()!=body) {
                last="both players do not yet occupy the same moving plot";return;
            }
            plot=body;
        } else if(atlas!=null || peerAtlas!=null) return;
        if(peer==null)return;
        var eye=mc.gameRenderer.getMainCamera();if(!eye.isInitialized())return;
        var pose=plot==null?null:plot.renderPose(e.getPartialTick().getGameTimeDeltaPartialTick(false));
        var marker=Vec3.atCenterOf(runway.sceneMarker());
        var direction=(pose==null?marker:pose.transformPosition(marker)).subtract(eye.getPosition());
        if(direction.lengthSqr()<.1 || direction.lengthSqr()>100){last="marker out of range: "+direction.length();return;}
        aim(p,direction);
        var own=ACTOR?runway.launchPad():runway.observerPad();
        var other=ACTOR?runway.observerPad():runway.launchPad();
        double offset=padError(p,plot,own),remoteOffset=padError(peer,plot,other);
        boolean ownMesh=section(mc,plot,own),peerMesh=section(mc,plot,other),markerMesh=section(mc,plot,runway.sceneMarker());
        double dot=direction.normalize().dot(new Vec3(eye.getLookVector()));
        last="ground="+p.onGround()+" offset="+offset+" peerOffset="+remoteOffset+" meshes="+ownMesh+"/"+peerMesh+"/"+markerMesh+" aim="+dot;
        if(!p.onGround()||offset>.18||remoteOffset>.22||!ownMesh||!peerMesh||!markerMesh||dot<.97) {
            steady=0;firstTick=-1;return;
        }
        if(firstTick<0)firstTick=p.tickCount;
        if(++steady<8||p.tickCount-firstTick<10||p.tickCount-sampled<6)return;
        sampled=p.tickCount;
        try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int green=0, w=pixels.getWidth(),h=pixels.getHeight();
            for(int y=h/3;y<h*2/3;y++)for(int x=w/3;x<w*2/3;x++) {
                int c=pixels.getPixelRGBA(x,y),r=c&255,g=c>>>8&255,b=c>>>16&255;
                if(g>42&&g>r*1.28&&g>b*1.55)green++;
            }
            last+=" central green marker pixels="+green;
            if(green<16)return; // real rendered surface, not only loaded block data
            pixels.writeToFile(MotionRun.DIR.resolve("snowball-"+ROLE+"-scene.png").toFile());
        }
        MotionRun.write(RECEIPT,"PASS "+ROLE+" firing scene "+last);
        done=true;
    }

    /** The actor aims up along the actual plot tangent in this stock item test. */
    public static Vec3 launchDirection(Player player) {
        if(!MotionRun.SNOWBALL||runway==null||!done)return null;
        var forward=MotionRun.axis(runway.ahead()).mul(.72).fma(.69,MotionRun.axis(runway.normal()));
        var a=PlanetAtlas.near(player);
        if(MotionRun.PLANET){if(a==null)return null;a.body().logicalPose().orientation().transform(forward);}
        return new Vec3(forward.x,forward.y,forward.z).normalize();
    }

    /** Where to look while waiting for the real entity; not a projectile state write. */
    public static Vec3 flightView(Player player) {
        if(!MotionRun.SNOWBALL||runway==null||!done)return null;
        var p=Vec3.atCenterOf(runway.launchPad().relative(runway.ahead(),4).relative(runway.normal(),5));
        var a=PlanetAtlas.near(player);
        if(MotionRun.PLANET){if(a==null)return null;return a.body().logicalPose().transformPosition(p);}
        return p;
    }
}
