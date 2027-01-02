package lvjia.nadir.planetqa;

import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.validation.motion.SnowballSceneClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import java.io.IOException;

import static lvjia.nadir.planetqa.SnowballInputServer.*;

@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class SnowballInputClient {
    private static final boolean ACTOR="actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static Snowball ball;
    private static int age,aimed,seenTicks,maxLife,drawn,lastFrameDraws,ageEligibleFrames,inFrustum,compiled,worldVisible;
    private static boolean done,clicked,intent,baked,otherPathFrame;
    @SubscribeEvent public static void receive(EntityJoinLevelEvent e) throws IOException {
        if(!ENABLED || ACTOR || !e.getLevel().isClientSide() || !(e.getEntity() instanceof Snowball s))return;
        if(s.getUUID().toString().equals(read("snowball-id.txt")))ball=s;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post e) throws IOException {
        if(!ENABLED||done||clicked)return;
        var mc=Minecraft.getInstance(); var p=mc.player;
        if(p==null||mc.level==null||mc.screen!=null||!read("snowball-armed.txt").equals("armed"))return;
        if(ACTOR) {
            if(!p.getMainHandItem().is(Items.SNOWBALL))return;
            var s=PlanetAtlas.near(p);
            if((s!=null)!=PLANET)return;
            var n=s==null?new org.joml.Vector3d(0,1,0):s.worldUp();var up=new Vec3(n.x,n.y,n.z);
            if(STANDALONE) {
                var direction=SnowballSceneClient.launchDirection(p);
                if(direction==null)return;
                aim(mc,direction);
            } else if(!intent) {
                intent=true;
                var tangent=p.getLookAngle().subtract(up.scale(p.getLookAngle().dot(up))).normalize();
                aim(mc,tangent.scale(.72).add(up.scale(.69)));
            }
            // Give the normal movement/look stream time to reach the server.
            if(++aimed<6)return;
            if(STANDALONE && PLANET) {
                if(aimed==6)write("snowball-aimed.txt","ready");
                if(!read("snowball-window.txt").startsWith("PASS"))return;
            }
            KeyMapping.click(mc.options.keyUse.getKey());clicked=true;
        } else {
            if(STANDALONE && PLANET && !read("snowball-window.txt").startsWith("PASS")) {
                var target=SnowballSceneClient.flightView(p);
                if(target!=null)aim(mc,target.subtract(mc.gameRenderer.getMainCamera().getPosition()));
                return;
            }
            if(++age>260) {
                write("snowball-peer.txt","FAIL observer: received="+(ball!=null)+" modelWrapped="+baked+" aliveTicks="+seenTicks
                    +" maxEntityAge="+maxLife+" ageEligibleFrames="+ageEligibleFrames+" inFrustum="+inFrustum+" compiledPhysicalSections="+compiled+" worldGateAccepts="+worldVisible+" matchingGroundDraws="+drawn+"; "+read("snowball-impact.txt"));done=true;return;
            }
            // The native entity-join event normally follows the server receipt. Retry
            // a lookup of the actual received UUID if the file/client event raced.
            if(ball==null && !read("snowball-id.txt").isEmpty()) {
                String id=read("snowball-id.txt");
                for(var entity:mc.level.entitiesForRendering())
                    if(entity instanceof Snowball s && s.getUUID().toString().equals(id)){ball=s;break;}
            }
            if(ball==null || ball.isRemoved()){
                var target=SnowballSceneClient.flightView(p);
                if(target!=null)aim(mc,target.subtract(mc.gameRenderer.getMainCamera().getPosition()));
                return;
            }
            seenTicks++;maxLife=Math.max(maxLife,ball.tickCount);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            aim(mc,ball.position().add(ball.getDeltaMovement().scale(.35)).subtract(mc.gameRenderer.getMainCamera().getPosition()));
        }
    }
    private static void aim(Minecraft mc,Vec3 delta){
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z))));
    }
    static void modelInstalled(){baked=true;}
    static void groundDraw() {
        if(!ENABLED || ACTOR || done || ball==null || ball.isRemoved() || ball.tickCount<3)return;
        // The observer holds no snowball, and the fixture has no dropped ones. The GROUND
        // model transform is emitted by the stock projectile draw after its close-camera guard.
        drawn++;
    }
    @SubscribeEvent public static void after(RenderFrameEvent.Post e) throws IOException {
        if(!ENABLED||ACTOR||done||ball==null||ball.isRemoved()||ball.tickCount<3)return;
        var mc=Minecraft.getInstance();
        ageEligibleFrames++;
        var eye=mc.gameRenderer.getMainCamera().getPosition();
        var frustum=mc.levelRenderer.getFrustum();
        boolean visible=frustum!=null&&mc.getEntityRenderDispatcher().shouldRender(ball,frustum,eye.x,eye.y,eye.z);
        boolean mesh=mc.levelRenderer.isSectionCompiled(ball.blockPosition());
        boolean vanillaGate=mesh||mc.level.isOutsideBuildHeight(ball.blockPosition());
        if(visible)inFrustum++;
        if(mesh)compiled++;
        if(vanillaGate)worldVisible++;
        boolean drewNow=drawn>lastFrameDraws;
        lastFrameDraws=drawn;
        // To expose the moving-plot regression, witness an actual draw when vanilla's
        // physical section is unavailable. In the ordinary control, require the opposite.
        if(!drewNow)return;
        if(STANDALONE && (!visible || vanillaGate==PLANET)) {
            if(!otherPathFrame) {
                try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(DIR.resolve("snowball-other-path.png").toFile());}
                otherPathFrame=true;
            }
            return;
        }
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())){image.writeToFile(DIR.resolve("snowball-peer.png").toFile());}
        write("snowball-peer.txt","PASS real observer received matching UUID="+ball.getUUID()+" and submitted stock snowball item model after age 2; entityAge="+ball.tickCount+" drawCalls="+drawn+" inFrustum="+visible+" physicalSection="+mesh+" vanillaWorldGate="+vanillaGate);
        done=true;
    }
}
