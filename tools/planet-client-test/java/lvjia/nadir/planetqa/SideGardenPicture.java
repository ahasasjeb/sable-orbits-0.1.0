package lvjia.nadir.planetqa;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/** Capture two real framebuffer images looking at the same spot. The only fixture change
 * between them is the server removing the flower. Do not use a CPU-rendered substitute. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class SideGardenPicture {
    private static final boolean ENABLED="blocks".equals(System.getenv("NADIR_QA_CASE"))
            && "actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static BlockPos flower;
    private static int first=-1,stableFrames,stage,yellowWith,lastSample=-100,greenWith;
    private static boolean done;
    private static int lastProbe=-100;
    private static boolean preview;
    private static Path dir(){return Path.of(System.getenv("NADIR_QA_DIR"));}
    @SubscribeEvent public static void point(ClientTickEvent.Post event) throws Exception {
        if(!ENABLED || done)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || !Files.exists(dir().resolve("blocks-fixture.txt")))return;
        if(flower==null){
            var xyz=Files.readString(dir().resolve("blocks-fixture.txt")).split(",");
            if(xyz.length!=3)return;
            flower=new BlockPos(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2]));
        }
        var body=PlanetAtlas.near(mc.player);
        if(body==null || !(body.body() instanceof ClientSubLevel) || PlanetAtlas.normal(body.local())!=Direction.EAST)return;
        var cam=mc.gameRenderer.getMainCamera(); if(!cam.isInitialized())return;
        var target=body.body().logicalPose().transformPosition(Vec3.atCenterOf(flower));
        var d=target.subtract(cam.getPosition());
        if(d.lengthSqr()>100 || d.lengthSqr()<1)return;
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    /** Diagnostic only: a preview of an unloaded scene NEVER satisfies the flower or sign checks. */
    private static void diagnose(RenderFrameEvent.Post event) throws Exception {
        if(!ENABLED || done)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || mc.player.tickCount-lastProbe<100)return;
        lastProbe=mc.player.tickCount;
        var eye=mc.gameRenderer.getMainCamera();
        StringBuilder s=new StringBuilder("tick=").append(lastProbe).append(" stage=").append(stage)
                .append(" first=").append(first).append(" steadyFrames=").append(stableFrames)
                .append(" ground=").append(mc.player.onGround()).append(" screen=")
                .append(mc.screen==null?"none":mc.screen.getClass().getSimpleName()).append(" overlay=")
                .append(mc.getOverlay()==null?"none":mc.getOverlay().getClass().getSimpleName())
                .append(" player=").append(mc.player.position()).append(" eye=").append(eye.getPosition())
                .append(" cameraInitialized=").append(eye.isInitialized())
                .append(" fixtureFile=").append(Files.exists(dir().resolve("blocks-fixture.txt")));
        var ground=PlanetAtlas.near(mc.player);
        if(ground!=null)s.append(" body=").append(ground.planet().type())
                .append(" local=").append(ground.local()).append(" face=").append(PlanetAtlas.normal(ground.local()));
        else s.append(" noNearbyPlanet");
        if(flower!=null){
            s.append(" flower=").append(flower.toShortString()).append(":").append(mc.level.getBlockState(flower))
                    .append(" turf=").append(mc.level.getBlockState(flower.west()))
                    .append(" sign=").append(mc.level.getBlockState(flower.south()));
            var rawSign=mc.level.getBlockEntity(flower.south());
            if(rawSign instanceof SignBlockEntity sign)s.append(" text=")
                    .append(sign.getFrontText().getMessage(1,false).getString()).append("/")
                    .append(sign.getBackText().getMessage(1,false).getString());
            else s.append(" signBE=").append(rawSign==null?"none":rawSign.getClass().getSimpleName());
            if(ground!=null && ground.body() instanceof ClientSubLevel b) {
                var pose=b.renderPose(event.getPartialTick().getGameTimeDeltaPartialTick(false));
                var aim=pose.transformPosition(Vec3.atCenterOf(flower)).subtract(eye.getPosition());
                s.append(" distance=").append(aim.length()).append(" aimDot=")
                        .append(aim.normalize().dot(new Vec3(eye.getLookVector())))
                        .append(" eyeInPlot=").append(pose.transformPositionInverse(eye.getPosition()));
                var mesh=b.getRenderData();
                if(mesh!=null){
                    var turf=SectionPos.of(flower.west());var bloom=SectionPos.of(flower);
                    s.append(" compiled(turf,bloom)=").append(mesh.isSectionCompiled(turf.x(),turf.y(),turf.z()))
                            .append(",").append(mesh.isSectionCompiled(bloom.x(),bloom.y(),bloom.z()));
                } else s.append(" noMesh");
            }
            if(!preview && lastProbe>=100 && mc.screen==null && mc.getOverlay()==null){
                try(var pix=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                    pix.writeToFile(dir().resolve("east-garden-diagnostic.png").toFile());
                }
                preview=true;
            }
        }
        Files.writeString(dir().resolve("blocks-gate-status.txt"),s+"\n",
                java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
    }
    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) throws Exception {
        diagnose(event);
        if(!ENABLED||done||flower==null)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null || mc.screen!=null || mc.getOverlay()!=null || !mc.player.onGround())return;
        if(!mc.level.getBlockState(flower.west()).is(Blocks.GRASS_BLOCK))return;
        if("1".equals(System.getenv("NADIR_QA_SIGN"))) {
            if(!(mc.level.getBlockEntity(flower.south()) instanceof SignBlockEntity sign)
                    || !sign.getFrontText().getMessage(1,false).getString().equals("NADIR"))return;
        }
        boolean present=mc.level.getBlockState(flower).is(Blocks.DANDELION);
        if((stage==0)!=present){first=-1;stableFrames=0;return;}
        var body=PlanetAtlas.near(mc.player);
        if(body==null || !(body.body() instanceof ClientSubLevel b) || PlanetAtlas.normal(body.local())!=Direction.EAST)return;
        var mesh=b.getRenderData();
        var turfSection=SectionPos.of(flower.west());
        var bloomSection=SectionPos.of(flower);
        if(mesh==null || !mesh.isSectionCompiled(turfSection.x(),turfSection.y(),turfSection.z())
                || !mesh.isSectionCompiled(bloomSection.x(),bloomSection.y(),bloomSection.z()))return;
        var eye=mc.gameRenderer.getMainCamera();
        var target=b.renderPose(event.getPartialTick().getGameTimeDeltaPartialTick(false)).transformPosition(Vec3.atCenterOf(flower));
        var aim=target.subtract(eye.getPosition());
        if(aim.lengthSqr()>100 || aim.normalize().dot(new Vec3(eye.getLookVector()))<.98)return;
        if(first<0)first=mc.player.tickCount;
        if(++stableFrames<20 || mc.player.tickCount-first<55 || mc.player.tickCount-lastSample<8)return;
        lastSample=mc.player.tickCount;
        int yellow=0,green=0;
        try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            for(int y=pixels.getHeight()/3;y<pixels.getHeight()*2/3;y++)for(int x=pixels.getWidth()/3;x<pixels.getWidth()*2/3;x++) {
                int abgr=pixels.getPixelRGBA(x,y), r=abgr&255, g=abgr>>>8&255, blue=abgr>>>16&255;
                // Saturated yellow, not grass/stone. The control accounts for background colors.
                if(g>26 && g>r*1.15 && blue<g*.7)green++;
                if(r>50 && g>40 && r>g*.90 && r<g*2.2 && blue<g*.45)yellow++;
            }
            // Server block states can arrive before the Sable section is uploaded. The turf
            // remains present in BOTH shots, so use it (not the feature under test) to check
            // that this is the intended scene rather than an empty sky framebuffer.
            if(green<128 && mc.player.tickCount-first<400)return;
            pixels.writeToFile(dir().resolve(stage==0?"east-garden.png":"east-garden-control.png").toFile());
            if(green<128) {
                Files.writeString(dir().resolve(GardenSigns.enabled()?"blocks-flowers.result":"qa-result.txt"),"FAIL blocks: real compiled scene never showed the unchanged turf control, green="+green);
                done=true;return;
            }
        }
        if(stage++==0){
            yellowWith=yellow;greenWith=green;Files.writeString(dir().resolve("blocks-with.done"),Integer.toString(yellowWith));first=-1;stableFrames=0;
        }else{
            boolean ok=yellowWith>10 && yellowWith-yellow>8;
            Files.writeString(dir().resolve(GardenSigns.enabled()?"blocks-flowers.result":"qa-result.txt"),(ok?"PASS":"FAIL")+" blocks real Earth east +X; ordinary dandelion on grass item-placed, flower/control central yellow pixels="+yellowWith+"/"+yellow+", unchanged turf green="+greenWith+"/"+green+"; compare PNGs for outward green top and plant");
            done=true;
        }
    }
}
