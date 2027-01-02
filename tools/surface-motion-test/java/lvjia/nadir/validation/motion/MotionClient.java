package lvjia.nadir.validation.motion;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.*;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.joml.*;

/** Measures the real rendered hand transform and the model matrix/legs passed to an ordinary armor layer. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class MotionClient {
    private static final boolean ACTOR="actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static final String role=ACTOR?"actor":"observer";
    private static boolean joined,terrain,placed,prepared,done;
    private static long joinedAt;
    private static MotionRun.Runway runway;
    private static int age,clock,localCount;
    private static String stage="wait";
    private static float walkStart,minLeg=999,maxLeg=-999,maxLimb,peakBob, minBob=999,idleLimb=0;
    private static double minHand=999,maxHand=-999,minDot=1,minAim=1;
    private static long handFrames,offFrames,modelFrames;
    private static double maxOffHand, minSide=999, maxSide=-999;
    private static Vector3d walkOrigin;
    private static double maxDisplacement;
    private static boolean shot, laneReady;
    private static int readyTicks, firstDrawTick=-1;
    private static long priorFrameCount;
    private static final int MIN_MOVING_FRAMES=12;

    /** Receiving block states alone is not enough on a moving plot: section meshes build
     * asynchronously. Look across the runway as a normal observer, and wait for each
     * sampled floor section on BOTH clients before starting the measured movement. */
    private static boolean compiledRunway(Minecraft mc, PlanetAtlas atlas) {
        var mesh = atlas!=null && atlas.body() instanceof dev.ryanhcode.sable.sublevel.ClientSubLevel b
                ? b.getRenderData() : null;
        for (int u : new int[]{-7,0,7}) {
            var p=runway.base().relative(runway.ahead(),u);
            if (!MotionRun.PLANET) {
                if (!mc.levelRenderer.isSectionCompiled(p)) return false;
            } else {
                var s=net.minecraft.core.SectionPos.of(p);
                if (mesh==null || !mesh.isSectionCompiled(s.x(),s.y(),s.z())) return false;
            }
        }
        return true;
    }
    static Vector3f upView=new Vector3f(), lookView=new Vector3f();
    static int preEntity;

    @SubscribeEvent public static void tick(ClientTickEvent.Pre event) {
        if(!MotionRun.RUN || done)return;
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null || mc.level==null)return;
        if(!joined){MotionRun.write(role+"-joined","ready");joined=true;joinedAt=System.nanoTime();mc.options.pauseOnLostFocus=false;}
        if(!terrain){
            if(runway==null)runway=MotionRun.Runway.decode(MotionRun.read("motion-track"));
            if(runway==null || !runway.installed(mc.level) || mc.screen!=null || mc.getOverlay()!=null)return;
            terrain=true;
            MotionRun.write(role+"-terrain","real runway received; interactive after "+(System.nanoTime()-joinedAt)/1_000_000+"ms");
        }
        if(MotionRun.read("motion-start").isEmpty())return;
        if(!placed){placed=true;clock=0;} clock++;
        var a=mc.level.players().stream().filter(e->e.getGameProfile().getName().equals("NadirActor")).findFirst().orElse(null);
        if(a==null){
            if(clock%100==0 && clock<1600) LogUtils.getLogger().info("MOTION {} waiting for tracking; at {}",role,p.position());
            return;
        }
        var atlas=PlanetAtlas.near(a);
        if(!prepared && clock%100==0 && clock<1600)
            LogUtils.getLogger().info("MOTION {} waiting to settle grounded={} actor={} own={}",role,p.onGround(),atlas==null?"no atlas":atlas.local(),p.position());
        if(MotionRun.PLANET && (atlas==null || atlas.planet().type()!=lvjia.nadir.universe.Celestial.EARTH))return;
        if(!prepared){
            double h=runway.height(p);
            if(clock>240 && (!p.onGround() || !(java.lang.Math.abs(h-.8)<.055))){
                MotionRun.write(role+"-spawn-error","grounded="+p.onGround()+" height="+h+" (expected .8)");
                if(ACTOR)MotionRun.write("qa-result.txt","FAIL actor could not settle: "+MotionRun.read(role+"-spawn-error"));
                return;
            }
            if(clock<55 || !p.onGround() || !(java.lang.Math.abs(h-.8)<.055))return;
            prepared=true;MotionRun.write(role+"-settled","ok");
        }
        if(ACTOR && !MotionRun.read("observer-spawn-error").isEmpty()){
            MotionRun.write("qa-result.txt","FAIL observer could not settle: "+MotionRun.read("observer-spawn-error"));done=true;return;
        }
        if(MotionRun.read("actor-settled").isEmpty() || MotionRun.read("observer-settled").isEmpty())return;
        if(!ACTOR) p.lookAt(EntityAnchorArgument.Anchor.EYES,a.getEyePosition());
        if (!laneReady) {
            readyTicks=compiledRunway(mc,atlas) ? readyTicks+1 : 0;
            if(readyTicks<6){
                if(clock==1800) MotionRun.write("qa-result.txt","FAIL "+role+" actual runway floor meshes never became ready");
                return;
            }
            laneReady=true;MotionRun.write(role+"-lane","compiled at tick "+clock);
        }
        if(MotionRun.read("actor-lane").isEmpty() || MotionRun.read("observer-lane").isEmpty())return;
        if(ACTOR && stage.equals("wait"))phase("first");
        if(!ACTOR) {
            String s=MotionRun.read("motion-stage");
            if(!s.isEmpty()&&!stage.equals(s))phase(s);
        }
        age++;
        if(stage.equals("first")||stage.equals("off")||stage.equals("third")){
            if(ACTOR){
                // Stable physical input, alternate up and down the runway (never patch positions).
                boolean forwards=(age/32)%2==0;
                mc.options.keyUp.setDown(forwards);
                mc.options.keyDown.setDown(!forwards);
            }
            var local=atlas==null?new Vector3d(a.getX(),a.getY(),a.getZ()):new Vector3d(atlas.local());
            if(walkOrigin==null)walkOrigin=new Vector3d(local);
            maxDisplacement=java.lang.Math.max(maxDisplacement,local.distance(walkOrigin));
            maxLimb=java.lang.Math.max(maxLimb,a.walkAnimation.speed());
            peakBob=java.lang.Math.max(peakBob,a.bob);minBob=java.lang.Math.min(minBob,a.bob);
            if (age%30==0 && localCount++<18)LogUtils.getLogger().info("MOTION {} {} {} ground={} walk={} limb={} bob={} r={} loc={}",role,stage,age,a.onGround(),a.walkDist,a.walkAnimation.speed(),a.bob,maxDisplacement,local);
            if(ACTOR && stage.equals("first") && age>=70 && handFrames>=3)phase("off");
            if(ACTOR && stage.equals("off") && age>=32 && offFrames>=3)phase("third");
            if(stage.equals("third") && age%30==0){
                var cam=mc.gameRenderer.getMainCamera();var eye=cam.getPosition();
                var frustum=mc.levelRenderer.getFrustum();
                LogUtils.getLogger().info("MOTION drawGate {} camera={} detached={} sectionCompiled={} outOfBuild={} inFrustum={} rendered={} subject={} cameraEye={} view={} handFrames={} handRange={}",
                    role,mc.options.getCameraType(),cam.isDetached(),mc.levelRenderer.isSectionCompiled(a.blockPosition()),mc.level.isOutsideBuildHeight(a.blockPosition()),
                    frustum!=null&&mc.getEntityRenderDispatcher().shouldRender(a,frustum,eye.x,eye.y,eye.z),modelFrames,a.position(),eye,cam.getLookVector(),handFrames,maxHand-minHand);
                if(atlas!=null && atlas.body() instanceof dev.ryanhcode.sable.sublevel.ClientSubLevel body){
                    var cp=body.getPlot().getCenterBlock();var up=PlanetAtlas.up(atlas.local());
                    var contact=new Vector3d(atlas.local()).fma(-SurfaceWalker.RADIUS-.01,up).add(cp.getX()+.5,cp.getY()+.5,cp.getZ()+.5);
                    var sec=net.minecraft.core.SectionPos.of(net.minecraft.core.BlockPos.containing(contact.x,contact.y,contact.z));
                    boolean mesh=body.getRenderData()!=null && body.getRenderData().isSectionCompiled(sec.x(),sec.y(),sec.z());
                    LogUtils.getLogger().info("MOTION support {} mesh={} tracked={} plotSection={}",role,mesh,dev.ryanhcode.sable.Sable.HELPER.getTrackingSubLevel(a)==body,sec);
                }
            }
            if(ACTOR && stage.equals("third") && (age>=82 && modelFrames>=MIN_MOVING_FRAMES && !MotionRun.read("observer-rendered").isEmpty() || age>=320)) {
                mc.options.keyUp.setDown(false);mc.options.keyDown.setDown(false);phase("idle");
            }
        } else if(stage.equals("idle") && age>=50){
            idleLimb=java.lang.Math.max(idleLimb,a.walkAnimation.speed());
            if(age>=90) {
                var rest=atlas==null?new Vector3d(a.getX(),a.getY(),a.getZ()):atlas.local();
                MotionRun.write(role+"-idle-position",rest.x+" "+rest.y+" "+rest.z);
                String result=String.format(java.util.Locale.ROOT,
                    "%s displacement=%.5f walkAdvance=%.5f maxLimb=%.5f idleLimb=%.5f bob=%.5f handFrames=%d handRange=%.6f lateral=%.6f..%.6f bobOffPeak=%.6f modelFrames=%d legRange=%.5f minUp=%.6f minHead=%.5f",
                    role,maxDisplacement,a.walkDist-walkStart,maxLimb,idleLimb,peakBob,handFrames,
                    handFrames==0?Double.NaN:maxHand-minHand,handFrames==0?Double.NaN:minSide,handFrames==0?Double.NaN:maxSide,
                    offFrames==0?Double.NaN:maxOffHand,modelFrames,modelFrames==0?Double.NaN:maxLeg-minLeg,
                    modelFrames==0?Double.NaN:minDot,modelFrames==0?Double.NaN:minAim);
                // Identical acceptance criteria on baseline, candidate and ordinary control.
                boolean moved = maxDisplacement>1 && modelFrames>=MIN_MOVING_FRAMES && (!ACTOR || handFrames>2);
                boolean capture=shot && java.nio.file.Files.isRegularFile(MotionRun.DIR.resolve("screenshots/motion-"+role+".png"));
                boolean correct = capture && maxLimb>.2 && idleLimb<.1 && maxLeg-minLeg>.25 && minDot>.97 && minAim>.95 && (!ACTOR||a.walkDist-walkStart>1 && peakBob>.035 && maxHand-minHand>.005 && minSide<-.015 && maxSide>.015 && offFrames>=3 && maxOffHand<.001);
                MotionRun.write(role+"-result",(moved && correct?"PASS ":"FAIL ")+result);
                if(!ACTOR)done=true;
                if(ACTOR && !MotionRun.read("observer-result").isEmpty()){
                    String r1=MotionRun.read("actor-result"),r2=MotionRun.read("observer-result");
                    String[] xyz=MotionRun.read("observer-idle-position").split(" ");
                    var remote=new Vector3d(Double.parseDouble(xyz[0]),Double.parseDouble(xyz[1]),Double.parseDouble(xyz[2]));
                    double gap=rest.distance(remote);
                    MotionRun.write("qa-result.txt",(r1.startsWith("PASS")&&r2.startsWith("PASS")&&gap<.5?"PASS ":"FAIL ")+"MOTION "+(MotionRun.PLANET?"planetary":"ordinary")+" restGap="+gap+" "+r1+"; "+r2);
                    done=true;
                }
            }
        }
    }
    private static void phase(String next){
        stage=next;age=0;
        if(ACTOR){
            if(next.equals("first") || next.equals("off") || next.equals("third")){
                var options=Minecraft.getInstance().options;
                options.bobView().set(!next.equals("off"));
                var desired=next.equals("third")?CameraType.THIRD_PERSON_BACK:CameraType.FIRST_PERSON;
                // Drive vanilla's actual F5 handler, including post-effect and frustum invalidation.
                for(var t=options.getCameraType(); t!=desired; t=t.cycle())
                    KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_F5));
            }
            MotionRun.write("motion-stage",next);
        }
        if(next.equals("first")) {
            var mc=Minecraft.getInstance();
            walkStart=mc.level.players().stream().filter(p->p.getGameProfile().getName().equals("NadirActor")).findFirst().orElseThrow().walkDist;
        }
    }
    @SubscribeEvent public static void hand(RenderHandEvent e){
        if(!MotionRun.RUN||!ACTOR||(!stage.equals("first")&&!stage.equals("off"))||e.getHand()!=InteractionHand.MAIN_HAND)return;
        // Camera inverse is a rotation; translation magnitude therefore measures actual hand bob, not camera yaw.
        var translation=e.getPoseStack().last().pose().getTranslation(new Vector3f());
        double d=translation.length();
        if(stage.equals("off")){maxOffHand=java.lang.Math.max(maxOffHand,d);offFrames++;return;}
        // GameRenderer premultiplies this hand pose by the camera-to-world quaternion.
        float x=Minecraft.getInstance().gameRenderer.getMainCamera().rotation().transformInverse(translation).x;
        minSide=java.lang.Math.min(minSide,x);maxSide=java.lang.Math.max(maxSide,x);
        minHand=java.lang.Math.min(minHand,d);maxHand=java.lang.Math.max(maxHand,d);handFrames++;
    }
    @SubscribeEvent public static void pre(RenderPlayerEvent.Pre e){
        if(!MotionRun.RUN||!stage.equals("third")||!e.getEntity().getGameProfile().getName().equals("NadirActor"))return;
        var p=e.getEntity();var a=PlanetAtlas.near(p);
        var up=a!=null?SurfaceWalker.interpolatedUp(a,p,e.getPartialTick()):new Vector3d(0,1,0);
        var look=SurfaceWalker.interpolatedLook(p,e.getPartialTick()).normalize();
        e.getPoseStack().last().pose().transformDirection(up.get(upView)).normalize();
        e.getPoseStack().last().pose().transformDirection(look.get(lookView)).normalize();preEntity=p.getId();
    }
    static void model(AbstractClientPlayer p,PoseStack ps,PlayerModel<AbstractClientPlayer> model){
        if(!MotionRun.RUN||!stage.equals("third")||p.getId()!=preEntity||!p.getGameProfile().getName().equals("NadirActor"))return;
        var up=ps.last().pose().transformDirection(new Vector3f(0,-1,0)).normalize();
        var look=ps.last().pose().transformDirection(new Vector3f(0,0,-1).rotateX(model.head.xRot).rotateY(model.head.yRot)).normalize();
        minDot=java.lang.Math.min(minDot,up.dot(upView));minAim=java.lang.Math.min(minAim,look.dot(lookView));
        minLeg=java.lang.Math.min(minLeg,model.leftLeg.xRot);maxLeg=java.lang.Math.max(maxLeg,model.leftLeg.xRot);modelFrames++;
        if(firstDrawTick<0)firstDrawTick=age;
        if(!ACTOR && modelFrames>=MIN_MOVING_FRAMES && age-firstDrawTick>=20 && maxLeg-minLeg>.25
                && MotionRun.read("observer-rendered").isEmpty())MotionRun.write("observer-rendered","ok");
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post e){
        if(!MotionRun.RUN||shot||!stage.equals("third"))return;
        boolean actuallyDrawn=modelFrames>priorFrameCount;
        priorFrameCount=modelFrames;
        if(!actuallyDrawn||age<20||Minecraft.getInstance().screen!=null||Minecraft.getInstance().getOverlay()!=null)return;
        Screenshot.grab(MotionRun.DIR.toFile(),"motion-"+role+".png",Minecraft.getInstance().getMainRenderTarget(),msg->{});
        shot=true;
    }
}
