package lvjia.nadir.planetqa.cart;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.Nadir;
import net.minecraft.client.*;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.joml.Vector3f;
import java.util.Locale;
import static lvjia.nadir.planetqa.cart.CartRange.*;

/** An ordinary right click + F5 + Shift. Render evidence comes from the original stock cart model
 * submission and actual player armor-layer pose, not inferred server positions or replacement meshes. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class CartViewCheck {
    private static final boolean ACTOR="actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static final String role=ACTOR?"actor":"observer";
    private static Minecart cart;
    private static ClientSubLevel host;
    private static boolean floorReady,sawMesh,diagnosticShot,mounted,aimed,done,firstShot,thirdShot,switched,left,askedLeave;
    private static int age,click,cartDraw,riderDraw,firstFrames,thirdFrames,startMounted,rotated,releaseTicks,sameDraw,brakedAt=-1,emptyRailFrames,emptyBackBoth;
    private static double cartUp=1,cartAxis=1,riderUp=1,horizon=1,maxEye,maxPick,travel,firstError,turnDot=1;
    private static Vec3 start,expectedUp,expectedAlong,riderExpected;
    private static Vec3 vec(Vector3f v){return new Vec3(v);}
    private static Vec3 transform(PoseStack s,Vec3 v){return vec(s.last().pose().transformDirection(v.toVector3f()).normalize());}
    private static String hit(HitResult h){
        return h instanceof EntityHitResult e ? "entity:"+e.getEntity().getStringUUID() : h instanceof BlockHitResult b ? h.getType()+":"+b.getBlockPos() : String.valueOf(h);
    }
    private static boolean compiled(Minecraft mc,BlockPos cell){
        var sec=SectionPos.of(cell);
        return PLANET ? host!=null && host.getRenderData()!=null && host.getRenderData().isSectionCompiled(sec.x(),sec.y(),sec.z()) : mc.levelRenderer.isSectionCompiled(cell);
    }
    private static AbstractClientPlayer actor(Minecraft mc) {
        return mc.level.players().stream().filter(x->x.getGameProfile().getName().equals("NadirActor")).findFirst().orElse(null);
    }
    private static void aim(AbstractClientPlayer p,Vec3 dir) {
        // Before boarding the walking player's angles are scene/physical; while aboard Sable saves
        // plot-relative yaw/pitch. Deliberately target the indicated basis, not a fake hit result.
        p.setYRot((float)Math.toDegrees(Math.atan2(-dir.x,dir.z)));
        p.setXRot((float)-Math.toDegrees(Math.atan2(dir.y,dir.horizontalDistance())));
    }
    private static Vec3 render(Vec3 plot,float partial){return host==null?plot:host.renderPose(partial).transformPosition(plot);}
    private static Vec3 normal(Vec3 plot,float partial){return host==null?plot:host.renderPose(partial).transformNormal(plot);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(!RUN||done)return;
        var mc=Minecraft.getInstance();mc.options.pauseOnLostFocus=false;
        var p=mc.player;if(p==null||mc.level==null)return;
        // A second native window can steal focus while the first logs in. Resume the pause
        // menu just as Esc would; never dismiss a receiving-level screen or fake chunk readiness.
        if(mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen)mc.setScreen(null);
        if(mc.screen==null && mc.getOverlay()==null && read(role+"-world").isEmpty())write(role+"-world","first ordinary login screen closed naturally");
        if(read("minecart-scout-start").isEmpty())return;
        if(origin==null){
            var s=read("minecart-range");if(s.isEmpty())return;var fields=s.split(" ");
            origin=new BlockPos(Integer.parseInt(fields[0]),Integer.parseInt(fields[1]),Integer.parseInt(fields[2]));
        }
        if(PLANET){
            if(!(Sable.HELPER.getContaining(mc.level,origin) instanceof ClientSubLevel b)){if(p.tickCount%60==0)write(role+"-preflight","waiting for real host at "+origin+" from "+p.position()+" screen="+mc.screen);return;}
            host=b;
        }
        if(!floorReady){
            if(p.tickCount%60==0)write(role+"-preflight","screen="+mc.screen+" overlay="+mc.getOverlay()+" ground="+p.onGround()+" position="+p.position()+" compiled="+compiled(mc,site(0,0,-4))+" launchRail="+mc.level.getBlockState(site(0,1,-4))+" host="+(host!=null)+" worldEye="+mc.gameRenderer.getMainCamera().getPosition());
            if(!mc.level.getBlockState(site(0,1,-4)).is(Blocks.POWERED_RAIL))return;
            var site=site(0,0,-4);
            aim(p,render(Vec3.atCenterOf(site),1).subtract(p.getEyePosition()));
            if(mc.screen!=null || mc.getOverlay()!=null)return;
            if(read(role+"-blocks").isEmpty())write(role+"-blocks","synced launch rail and left loading screen naturally");
            if(read("minecart-positioned").isEmpty() || !p.onGround())return;
            // A peer looking from the adjacent section need not already have compiled the
            // launch cell for the SERVER to place a cart. Verify the stock mesh while the
            // actor/peer can actually see the moving train; never infer a draw from this flag.
            floorReady=true;write(role+"-platform","interactive grounded player; launchMesh="+compiled(mc,site));
        }
        String id=read("minecart-uuid");if(id.isEmpty())return;
        if(cart==null)for(var e:mc.level.entitiesForRendering())if(e instanceof Minecart c && c.getStringUUID().equals(id)){cart=c;start=c.position();break;}
        if(cart==null){
            if(p.tickCount%60==0)write(role+"-progress","waiting for actual tracked cart "+id+" local player="+p.position()+" compiled="+compiled(mc,site(0,0,-4)));
            return;
        }
        age++;
        var a=actor(mc);if(a==null)return;
        var point=render(cart.position().add(outward().scale(.3)),1);var eye=p.getEyePosition();
        boolean seat=a.getVehicle()==cart;
        if(age%40==1)write(role+"-progress","age="+age+" rider="+seat+" platform="+floorReady+" pick="+hit(mc.hitResult)+" clicks="+click+" cart/rider draws="+cartDraw+"/"+riderDraw+
                " first/F5="+firstFrames+"/"+thirdFrames+" eye="+eye+" physicalCart="+point+" origin="+origin+" host="+(host!=null)+" travel="+travel+" screen="+mc.screen);
        travel=Math.max(travel,cart.position().subtract(start).dot(forward()));
        if(!mounted && seat){mounted=true;startMounted=age;}
        if(!mounted){
            aim(p,point.subtract(eye));
            if(ACTOR && mc.hitResult instanceof EntityHitResult h && h.getEntity()==cart && (click==0 || age-click>30)){
                KeyMapping.click(mc.options.keyUse.getKey());click=age;
            }
            return;
        }
        if(!seat && !askedLeave && read("actor-leaving").isEmpty())return;
        if(!seat){
            mc.options.keyShift.setDown(false);
            if(ACTOR && !p.onGround() || ++releaseTicks<3)return;
            write(role+"-left","confirmed actual dismount for cart "+id);done=true;return;
        }
        if(ACTOR && !aimed) {
            var dir=forward().scale(.94).add(axis(FACE.east).scale(.34)).normalize();
            aim(p,dir); // let the new mount angles reach the ordinary movement stream first
            aimed=true;
        }
        if(!ACTOR){
            var cam=mc.gameRenderer.getMainCamera();float partial=cam.getPartialTickTime();
            var at=new Vec3(cart.xOld,cart.yOld,cart.zOld).lerp(cart.position(),partial);
            aim(p,render(at.add(outward().scale(.5)),partial).subtract(cam.getPosition()));
        }
        if(ACTOR && !switched && firstFrames>=4){
            // Actual Entity.turn input: horizontal movement must not tilt into the rail floor.
            if(rotated++==0) {
                p.turn(30,0);
                var look=p.getLookAngle();var up=normal(outward(),1);
                turnDot=1-Math.abs(look.dot(up));return;
            }
            KeyMapping.click(mc.options.keyTogglePerspective.getKey());switched=true;
        }
        if(!left && (ACTOR?thirdFrames>=4:cartDraw>=2 && riderDraw>=2 && sawMesh)){
            left=true;write(role+"-mounted","sees the real connection/rider UUID="+a.getStringUUID()+" cart="+id);
        }
        if(read("minecart-braked").isEmpty() || age-startMounted<55)return;
        if(brakedAt<0)brakedAt=age;
        // Give the stopped cart and the remote rider a real interval in which to share a frame.
        // If it never happens, publish the actual failure and still exercise ordinary dismount.
        if(age-brakedAt<25 || (sameDraw<2 || travel<4) && age-brakedAt<120)return;
        // Let each process observe the stop independently before dismounting.
        if(!java.nio.file.Files.exists(DIR.resolve(role+"-proof"))) {
            boolean photo=java.nio.file.Files.isRegularFile(DIR.resolve("minecart-"+role+"-rear.png"));
            boolean ok=sawMesh && cartDraw>=3 && riderDraw>=3 && cartUp>.97 && cartAxis>.97 && riderUp>.97 && sameDraw>=1 && photo && travel>4 &&
                    (!ACTOR || firstFrames>=4 && thirdFrames>=4 && maxEye<.08 && maxPick<.08 && firstError<.08 && horizon>.96 && turnDot>.98 && firstShot);
            write(role+"-proof",String.format(Locale.ROOT,"%s track=%.4f cartFrames=%d riderFrames=%d sameFrame=%d compiledRail=%b emptyBackingBoth=%d/%d drawnUp=%.5f railAxis=%.5f seatedUp=%.5f FP/F5=%d/%d cameraUp=%.5f eye/pick/F5Error=%.5f/%.5f/%.5f mouse=%.5f",
                    ok?"PASS":"FAIL",travel,cartDraw,riderDraw,sameDraw,sawMesh,emptyBackBoth,emptyRailFrames,cartUp,cartAxis,riderUp,firstFrames,thirdFrames,horizon,maxEye,maxPick,firstError,turnDot));
        }
        if(ACTOR&&!read("observer-proof").isEmpty()&&!askedLeave){
            write("actor-leaving","ordinary shift input");mc.options.keyShift.setDown(true);askedLeave=true;
        }
    }

    @SubscribeEvent public static void playerPre(RenderPlayerEvent.Pre event) {
        if(!RUN || !mounted || cart==null || event.getEntity().getVehicle()!=cart)return;
        riderExpected=transform(event.getPoseStack(),outward()); // includes Sable's host rotation, not the player pose
    }
    public static void drewRider(AbstractClientPlayer p,PoseStack poses,PlayerModel<AbstractClientPlayer> model) {
        if(!RUN || !mounted || p.getVehicle()!=cart || cart==null || riderExpected==null || !model.riding)return;
        riderDraw++;riderUp=Math.min(riderUp,transform(poses,new Vec3(0,-1,0)).dot(riderExpected));
    }
    public static void beforeCart(AbstractMinecart c,PoseStack ps) {
        if(!RUN || c!=cart)return;
        expectedUp=transform(ps,outward());expectedAlong=transform(ps,forward());
    }
    public static void drewCart(AbstractMinecart c,PoseStack ps){
        if(!RUN || c!=cart || expectedUp==null)return;
        cartDraw++;cartUp=Math.min(cartUp,transform(ps,new Vec3(0,-1,0)).dot(expectedUp));
        cartAxis=Math.min(cartAxis,Math.abs(transform(ps,new Vec3(1,0,0)).dot(expectedAlong)));
    }
    private static int previousCart,previousPlayer;
    private static void shot(String suffix) {
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {image.writeToFile(DIR.resolve("minecart-"+role+"-"+suffix+".png").toFile());}
        catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) {
        if(!RUN || done || !mounted || cart==null)return;
        var mc=Minecraft.getInstance();var a=actor(mc);
        if(a==null || a.getVehicle()!=cart || mc.screen!=null || mc.getOverlay()!=null)return;
        boolean both=cartDraw>previousCart && riderDraw>previousPlayer;previousCart=cartDraw;previousPlayer=riderDraw;
        if(both)sameDraw++;
        boolean railMesh=compiled(mc,cart.blockPosition()) || compiled(mc,cart.blockPosition().relative(FACE.down));
        sawMesh |= railMesh;
        if(railMesh && !mc.levelRenderer.isSectionCompiled(a.blockPosition()) && (!ACTOR || mc.options.getCameraType()==CameraType.THIRD_PERSON_BACK)) {
            emptyRailFrames++;
            if(both)emptyBackBoth++;
        }
        if(!diagnosticShot && !both && (!ACTOR && age-startMounted>=15 || ACTOR && thirdFrames>=6)) {
            shot("third-diagnostic");diagnosticShot=true;
        }
        var cam=mc.gameRenderer.getMainCamera();float partial=cam.getPartialTickTime();
        if(!ACTOR){
            if(age%25==0){var goal=render(cart.position().add(outward().scale(.5)),partial).subtract(cam.getPosition());write("observer-view","dot="+goal.normalize().dot(vec(cam.getLookVector()))+" range="+goal.length()+" railMesh="+railMesh+" bodyMesh="+(host==null?"ordinary":host.getRenderData())+" view="+cam.getPosition()+" target="+goal.add(cam.getPosition()));}
            if(both && travel>=3.5 && !thirdShot){shot("rear");thirdShot=true;}return;
        }
        if(!aimed || age-startMounted<5 || askedLeave)return;
        var up=normal(outward(),partial);var view=new Vec3(cam.getLookVector());
        var expected=up.subtract(view.scale(view.dot(up))).normalize();
        if(expected.lengthSqr()>.9)horizon=Math.min(horizon,expected.dot(vec(cam.getUpVector())));
        boolean rest=read("minecart-power").isEmpty();
        // Independent stock attachment geometry (0.1875 passenger, 0.6 player attachment), not a call into the fix.
        var axle=new Vec3(cart.xOld,cart.yOld,cart.zOld).lerp(cart.position(),partial);
        var nativeEye=render(axle.add(outward().scale(.1875-.6+a.getEyeHeight())),partial);
        if(mc.options.getCameraType()==CameraType.FIRST_PERSON) {
            if(rest) {
                maxEye=Math.max(maxEye,nativeEye.distanceTo(cam.getPosition()));
                maxPick=Math.max(maxPick,nativeEye.distanceTo(Sable.HELPER.getEyePositionInterpolated(a,partial)));
            }
            firstFrames++;
            if(!firstShot){shot("first");firstShot=true;}
        }
        if(mc.options.getCameraType()==CameraType.THIRD_PERSON_BACK){
            thirdFrames++;
            if(rest)firstError=Math.max(firstError,nativeEye.subtract(cam.getPosition()).subtract(view.scale(4)).length());
            if(both && travel>=3.5 && !thirdShot){shot("rear");thirdShot=true;}
        }
    }
}
