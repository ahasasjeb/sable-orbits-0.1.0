package lvjia.nadir.cameracheck;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Vector3d;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;

/** Real renderer with a dedicated-server connection, first observing regular main-camera frames
 * and F5, then probing known walls. The second phase temporarily poses the same local player
 * and edits client-only plot cells; no test position, block, correction or packet is sent. */
@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
public final class CameraChecks {
    private static final boolean ENABLED = CameraLanding.RUN
            && "actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static final boolean ORDINARY = "ordinary".equals(System.getenv("NADIR_QA_WORLD"));
    private static final double R=.3;
    private static boolean done;
    private static CameraType initial;
    private static int normalizeTick=-100, stage, start, lastTick=-1, rearFrames, frontFrames, faces;
    private static final StringBuilder rows = new StringBuilder();
    private static double maxEye, maxPick, maxCrouch, maxTangent, minWall=Double.POSITIVE_INFINITY, maxWall,
            maxOpen, minUp=1, minLook=1, minRenderRange=Double.POSITIVE_INFINITY, maxRenderRange;

    @SubscribeEvent public static void frame(RenderFrameEvent.Post e) {
        if (!ENABLED || done) return;
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || mc.player.tickCount<50 || mc.screen!=null || mc.getOverlay()!=null) return;
        var p=mc.player;
        var camera=mc.gameRenderer.getMainCamera();
        if (!camera.isInitialized() || camera.getEntity()!=p) return;
        var dir=Path.of(System.getenv("NADIR_QA_DIR"));
        try {
            if(!CameraLanding.priorDone(dir))return;
            var surface=PlanetAtlas.near(p);
            if (!ORDINARY && (surface==null || !(surface.body() instanceof ClientSubLevel)
                    || !Files.isRegularFile(dir.resolve("camera-landed.txt"))
                    || PlanetAtlas.normal(surface.local())!=Direction.EAST || !p.onGround())) return;
            if (stage==0) {
                if(initial==null)initial=mc.options.getCameraType();
                if (!mc.options.getCameraType().isFirstPerson()) {
                    if(!CameraLanding.EXTRA)throw new IllegalStateException("fixture expects a fresh first-person client");
                    // A preceding gait run ends in third person. Use the actual cycle binding
                    // to get to the same starting state as the standalone case.
                    if(p.tickCount-normalizeTick>=3){KeyMapping.click(mc.options.keyTogglePerspective.getKey());normalizeTick=p.tickCount;}
                    return;
                }
                // Let Minecraft.handleKeybinds switch modes, invalidate the view and update post effects.
                KeyMapping.click(mc.options.keyTogglePerspective.getKey());
                stage=1; start=p.tickCount; return;
            }
            if (!camera.isDetached() || (stage==1 && mc.options.getCameraType()!=CameraType.THIRD_PERSON_BACK)
                    || (stage==2 && mc.options.getCameraType()!=CameraType.THIRD_PERSON_FRONT)) return;
            float partial=e.getPartialTick().getGameTimeDeltaPartialTick(false);
            if (stage<3) {
                if (stage==1) rearFrames++; else frontFrames++;
                double range=camera.getPosition().distanceTo(p.getEyePosition(partial));
                minRenderRange=Math.min(minRenderRange,range); maxRenderRange=Math.max(maxRenderRange,range);
                if (p.tickCount-start<14) return;
                try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    image.writeToFile(dir.resolve(stage==1?"camera-rear.png":"camera-front.png").toFile());
                }
                if (stage++==1) { KeyMapping.click(mc.options.keyTogglePerspective.getKey()); start=p.tickCount; return; }
            }
            // Run at most one calibrated face per client tick (actual renderer partial and Sable pose).
            if (lastTick==p.tickCount) return;
            lastTick=p.tickCount;
            if (ORDINARY) {
                ordinary(mc,p,partial);
            } else {
                testFace(mc,p,surface,Direction.values()[faces++],partial);
                if (faces<6) return;
                ridge(mc,p,surface);
            }
            mc.options.setCameraType(initial);
            boolean ok=rearFrames>0 && frontFrames>0 && maxEye<.015 && maxPick<.015
                    && (ORDINARY || maxCrouch<.015 && maxTangent<.015 && maxOpen<.02
                    && minWall>1.25 && maxWall<1.8 && minUp>.999 && minLook>.999);
            String summary=String.format(Locale.ROOT,
                    "%s camera %s renderFrames=%d/%d observedRange=%.5f..%.5f maxEyeError=%.6f pick=%.6f",
                    ok?"PASS":"FAIL",ORDINARY?"ordinary":"planetary",rearFrames,frontFrames,minRenderRange,maxRenderRange,maxEye,maxPick);
            if(!ORDINARY)summary+=String.format(Locale.ROOT,
                    " faces=%d crouch=%.6f tangent=%.6f wall=%.5f..%.5f openError=%.6f minUp=%.6f minLook=%.6f",
                    faces,maxCrouch,maxTangent,minWall,maxWall,maxOpen,minUp,minLook);
            Files.writeString(dir.resolve("camera-measurements.txt"),rows.toString());
            System.out.println(summary); Files.writeString(dir.resolve(CameraLanding.resultFile()),summary); done=true;
        } catch (Throwable failure) {
            failure.printStackTrace(); done=true;
            if (initial!=null) mc.options.setCameraType(initial);
            try { Files.writeString(dir.resolve(CameraLanding.resultFile()),"FAIL camera: "+failure); }
            catch(Exception output){throw new IllegalStateException(output);}
        }
    }

    private static Vector3d v(Vec3 p) { return new Vector3d(p.x,p.y,p.z); }
    private static Vec3 vec(Vector3d p) { return new Vec3(p.x,p.y,p.z); }
    private static Vector3d axis(Direction d) { return new Vector3d(d.getStepX(),d.getStepY(),d.getStepZ()); }
    private static float yaw(Vector3d v) { return (float)Math.toDegrees(Math.atan2(-v.x,v.z)); }
    private static float pitch(Vector3d v) { return (float)-Math.toDegrees(Math.atan2(v.y,Math.hypot(v.x,v.z))); }
    private static void place(LocalPlayer p,ClientSubLevel b,Vec3 foot,Direction look) {
        var current=b.logicalPose().transformPosition(foot);
        var old=b.lastPose().transformPosition(foot);
        p.setPos(current.x,current.y-R,current.z); p.xo=old.x;p.yo=old.y-R;p.zo=old.z;
        var dir=b.logicalPose().orientation().transform(axis(look)); var prev=b.lastPose().orientation().transform(axis(look));
        p.setYRot(yaw(dir));p.setXRot(pitch(dir));p.yRotO=yaw(prev);p.xRotO=pitch(prev);
    }
    private static void change(ClientLevel l,BlockPos pos,BlockState state) {
        l.getChunkAt(pos).setBlockState(pos,state,false);
        if (l.getBlockState(pos)!=state) throw new IllegalStateException("plot fixture cell unavailable: "+pos);
    }

    private static void testFace(Minecraft mc,LocalPlayer p,PlanetAtlas surface,Direction normal,float partial) {
        var b=(ClientSubLevel)surface.body();
        var level=mc.level;var cam=mc.gameRenderer.getMainCamera();var saveType=mc.options.getCameraType();
        var oldPos=p.position(); var oldOld=new Vec3(p.xo,p.yo,p.zo);var basis=new float[]{p.getYRot(),p.getXRot(),p.yRotO,p.xRotO};
        var oldPose=p.getPose();var oldTracking=Sable.HELPER.getTrackingSubLevel(p);
        var edited=new LinkedHashMap<BlockPos,BlockState>();
        // Below the exterior surface so the clip fixture is within the real plot's tracked bounds.
        var pivot=b.getPlot().getCenterBlock().relative(normal,Math.max(8,(int)surface.planet().side()/2-5));
        Direction along=normal.getAxis()==Direction.Axis.Z?Direction.EAST:Direction.SOUTH;
        Direction other=Direction.fromDelta((int)axis(normal).cross(axis(along)).x,(int)axis(normal).cross(axis(along)).y,(int)axis(normal).cross(axis(along)).z);
        var foot=Vec3.atCenterOf(pivot);
        var render=b.renderPose(partial); var outward=vec(render.orientation().transform(axis(normal)));var shaft=vec(render.orientation().transform(axis(along)));
        try {
            for(int h=-3;h<=4;h++)for(int s=-6;s<=2;s++)for(int i=-2;i<=2;i++){
                var at=pivot.relative(normal,h).relative(along,s).relative(other,i);
                if(level.getBlockEntity(at)!=null)throw new IllegalStateException("unexpected block entity in disposable fixture");
                var was=level.getBlockState(at); if (!was.isAir()) { edited.put(at,was);change(level,at,Blocks.AIR.defaultBlockState()); }
            }
            ((EntityMovementExtension)p).sable$setTrackingSubLevel(b);
            p.setPose(Pose.STANDING);place(p,b,foot,along);
            if (SurfaceWalker.surface(p)==null) throw new IllegalStateException("walker not attached to "+normal);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            cam.setup(level,p,false,false,partial);for(int j=0;j<32;j++)cam.tick();
            cam.setup(level,p,false,false,partial);
            var eye=render.transformPosition(foot).add(outward.scale(p.getEyeHeight()-R));
            double err=cam.getPosition().distanceTo(eye);maxEye=Math.max(maxEye,err);
            double pick=Sable.HELPER.getEyePositionInterpolated(p,partial).distanceTo(eye);
            minUp=Math.min(minUp,new Vec3(cam.getUpVector()).dot(outward));
            var wallCell=pivot.relative(normal).relative(along,-2);
            double low=Double.POSITIVE_INFINITY,high=0;
            for(boolean reversed:new boolean[]{false,true}) {
                mc.options.setCameraType(reversed?CameraType.THIRD_PERSON_FRONT:CameraType.THIRD_PERSON_BACK);
                place(p,b,foot,reversed?along.getOpposite():along);
                cam.setup(level,p,true,reversed,partial);
                maxOpen=Math.max(maxOpen,Math.abs(cam.getPosition().distanceTo(eye)-4));
                minLook=Math.min(minLook,new Vec3(cam.getLookVector()).dot(shaft));
                minUp=Math.min(minUp,new Vec3(cam.getUpVector()).dot(outward));
                if (!edited.containsKey(wallCell))edited.put(wallCell,Blocks.AIR.defaultBlockState());
                change(level,wallCell,Blocks.STONE.defaultBlockState());
                cam.setup(level,p,true,reversed,partial);
                var boom=cam.getPosition().subtract(eye); double signed=-boom.dot(shaft);
                low=Math.min(low,signed); high=Math.max(high,signed);
                maxTangent=Math.max(maxTangent,boom.add(shaft.scale(signed)).length());
                change(level,wallCell,Blocks.AIR.defaultBlockState());
            }
            minWall=Math.min(minWall,low);maxWall=Math.max(maxWall,high);
            mc.options.setCameraType(CameraType.FIRST_PERSON);float standing=p.getEyeHeight();
            p.setPose(Pose.CROUCHING);place(p,b,foot,along);float crouching=p.getEyeHeight();
            double peak=0;float prev=standing,cur=standing;
            for(int j=0;j<8;j++) {
                cam.setup(level,p,false,false,partial);
                var expected=render.transformPosition(foot).add(outward.scale(prev+(cur-prev)*partial-R));
                peak=Math.max(peak,cam.getPosition().distanceTo(expected));
                // Pointing is physical, not eased like the camera after a stance change.
                var physical=render.transformPosition(foot).add(outward.scale(crouching-R));
                pick=Math.max(pick,Sable.HELPER.getEyePositionInterpolated(p,partial).distanceTo(physical));
                prev=cur;cur+=(crouching-cur)*.5f;cam.tick();
            }
            maxCrouch=Math.max(maxCrouch,peak);maxPick=Math.max(maxPick,pick);
            rows.append(String.format(Locale.ROOT,"%s eye=%.7f wall=%.6f..%.6f stance=%.7f pick=%.7f partial=%.4f%n",normal,err,low,high,peak,pick,partial));
        } finally {
            for (var pair:edited.entrySet())change(level,pair.getKey(),pair.getValue());
            p.setPose(oldPose);p.setPos(oldPos);p.xo=oldOld.x;p.yo=oldOld.y;p.zo=oldOld.z;
            p.setYRot(basis[0]);p.setXRot(basis[1]);p.yRotO=basis[2];p.xRotO=basis[3];
            ((EntityMovementExtension)p).sable$setTrackingSubLevel(oldTracking);
            mc.options.setCameraType(saveType);cam.setup(level,p,true,true,partial);
            for(int j=0;j<32;j++)cam.tick();cam.setup(level,p,true,true,partial);
        }
    }

    // The logical planet snaps each tick, while the body mesh is rendered between poses.
    // Sample a known side-to-top ridge from the same two snapshots at 17 render times.
    private static void ridge(Minecraft mc,LocalPlayer p,PlanetAtlas surface) {
        var b=(ClientSubLevel)surface.body(); var cam=mc.gameRenderer.getMainCamera();
        var core=Vec3.atCenterOf(b.getPlot().getCenterBlock()); double r=surface.planet().side()/2;
        var from=new Vec3(r-.4,r+.4,0);var to=new Vec3(r+.4,r-.4,0);
        Vec3 pos=p.position(), old=new Vec3(p.xo,p.yo,p.zo);
        float yaw=p.getYRot(),pitch=p.getXRot(),yawO=p.yRotO,pitchO=p.xRotO;
        var oldType=mc.options.getCameraType();
        try {
            place(p,b,core.add(to),Direction.SOUTH);
            var previous=b.lastPose().transformPosition(core.add(from));
            p.xo=previous.x;p.yo=previous.y-R;p.zo=previous.z;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            for(int j=0;j<32;j++)cam.tick();
            double worst=0,pick=0;
            for(int i=0;i<=16;i++) {
                float t=i/16f;cam.setup(mc.level,p,false,false,t);
                var local=v(from.lerp(to,t)); var vertical=PlanetAtlas.up(local);
                var expected=b.renderPose(t).transformPosition(core.add(vec(local)).add(vec(vertical).scale(p.getEyeHeight()-R)));
                worst=Math.max(worst,cam.getPosition().distanceTo(expected));
                pick=Math.max(pick,Sable.HELPER.getEyePositionInterpolated(p,t).distanceTo(expected));
            }
            maxEye=Math.max(maxEye,worst);maxPick=Math.max(maxPick,pick);
            rows.append(String.format(Locale.ROOT,"ridge 17 partial ticks maxEyeError=%.6f maxPickError=%.6f%n",worst,pick));
        } finally {
            mc.options.setCameraType(oldType);p.setPos(pos);p.xo=old.x;p.yo=old.y;p.zo=old.z;
            p.setYRot(yaw);p.setXRot(pitch);p.yRotO=yawO;p.xRotO=pitchO;
            cam.setup(mc.level,p,true,true,mc.getTimer().getGameTimeDeltaPartialTick(false));
        }
    }

    private static void ordinary(Minecraft mc,LocalPlayer p,float partial) {
        // Unmodified overworld horizon and vanilla eye advancement in first person.
        if(SurfaceWalker.surface(p)!=null) throw new IllegalStateException("ordinary controls on a surface");
        var cam=mc.gameRenderer.getMainCamera();mc.options.setCameraType(CameraType.FIRST_PERSON);
        for(int i=0;i<32;i++)cam.tick();
        cam.setup(mc.level,p,false,false,partial);
        var expected=new Vec3(p.xo,p.yo,p.zo).lerp(p.position(),partial).add(0,p.getEyeHeight(),0);
        maxEye=cam.getPosition().distanceTo(expected);
        maxPick=Sable.HELPER.getEyePositionInterpolated(p,partial).distanceTo(expected);
        rows.append("ordinary first-person eye=").append(maxEye).append(" pick=").append(maxPick).append('\n');
    }
}
