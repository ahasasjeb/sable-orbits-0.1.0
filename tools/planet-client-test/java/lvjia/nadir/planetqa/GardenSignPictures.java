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
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/** Scores actual, localized colored ink in the framebuffer. A synced sign BE is only a readiness check. */
@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class GardenSignPictures {
    private static final boolean ENABLED=GardenSigns.enabled() && "actor".equals(System.getenv("NADIR_QA_ROLE"));
    private static int shot,start=-1,steady,stableTick=-1,sampled=-1;
    private static String last="waiting for the positioned actor / compiled mesh";
    private static BlockPos flower;
    private static Path dir(){return Path.of(System.getenv("NADIR_QA_DIR"));}
    private static boolean ready(){return ENABLED && shot<3 && Files.exists(dir().resolve(GardenSigns.name(shot)+".ready"));}
    private static Vec3 target(){
        return Vec3.atCenterOf(GardenSigns.sign(flower,shot)).add(shot==2?.08:.36,shot==2?.39:0,0);
    }

    @SubscribeEvent public static void point(ClientTickEvent.Post event) throws Exception {
        if(!ready())return;
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return;
        if(flower==null){
            String[] p=Files.readString(dir().resolve("blocks-fixture.txt")).split(",");
            flower=new BlockPos(Integer.parseInt(p[0]),Integer.parseInt(p[1]),Integer.parseInt(p[2]));
        }
        int tick=mc.player.tickCount;
        if(start<0)start=tick;
        if(tick-start>300) {
            try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
                pixels.writeToFile(dir().resolve(GardenSigns.name(shot)+".png").toFile());
            }
            finish("FAIL "+GardenSigns.name(shot)+": "+last);return;
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON);mc.options.hideGui=true;
        mc.options.fov().set(40); // close-up of the actual sign, not a redrawn label
    }

    @SubscribeEvent public static void frame(RenderFrameEvent.Post event) throws Exception {
        if(!ready() || flower==null || start<0)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.screen!=null||mc.getOverlay()!=null)return;
        var ground=PlanetAtlas.near(mc.player);
        if(ground==null || !(ground.body() instanceof ClientSubLevel b) || PlanetAtlas.normal(ground.local())!=Direction.EAST)return;
        var pose=b.renderPose(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        var eye=mc.gameRenderer.getMainCamera();if(!eye.isInitialized())return;
        var t=target();var aim=pose.transformPosition(t).subtract(eye.getPosition());
        // Both points belong to the just-drawn frame. Subtracting this eye from the
        // NEXT logical body position introduces a large angular error at 2 blocks.
        // Only aim the player's next frame; do not directly rotate the measured camera.
        if(aim.lengthSqr()<.1 || aim.lengthSqr()>100)return;
        mc.player.setYRot((float)Math.toDegrees(Math.atan2(-aim.x,aim.z)));
        mc.player.setXRot((float)-Math.toDegrees(Math.atan2(aim.y,Math.hypot(aim.x,aim.z))));
        if(!mc.player.onGround())return;
        var at=GardenSigns.sign(flower,shot);
        if(!(mc.level.getBlockEntity(at) instanceof SignBlockEntity sign))return;
        var visible=shot==1?sign.getBackText():sign.getFrontText();
        var label=switch(shot){case 0->"NADIR";case 1->"BACK";default->"WALL";};
        if(!visible.getMessage(1,false).getString().equals(label))return;
        var s=SectionPos.of(at);var mesh=b.getRenderData();
        if(mesh==null || !mesh.isSectionCompiled(s.x(),s.y(),s.z()))return;
        var localEye=pose.transformPositionInverse(eye.getPosition());
        double side=(localEye.y-t.y)*(shot==1?1:-1);
        double dot=aim.normalize().dot(new Vec3(eye.getLookVector()));
        if(side<1||side>4||Math.abs(localEye.z-t.z)>1||dot<.995) {
            steady=0;stableTick=-1;last="eye="+localEye+" side="+side+" aim="+dot;return;
        }
        int tick=mc.player.tickCount;
        if(stableTick<0)stableTick=tick;
        if(++steady<12 || tick-stableTick<18 || tick-sampled<5)return;
        sampled=tick;
        int n=0,other=0,minX=100000,maxX=-1,minY=100000,maxY=-1;
        try(var pixels=Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            int w=pixels.getWidth(),h=pixels.getHeight();
            for(int y=h/3;y<h*2/3;y++)for(int x=w/3;x<w*2/3;x++){
                int c=pixels.getPixelRGBA(x,y),r=c&255,g=c>>>8&255,bv=c>>>16&255;
                boolean magenta=r>130&&bv>130&&g<60,cyan=g>130&&bv>130&&r<60,red=r>130&&g<60&&bv<60;
                boolean wanted=shot==0?magenta:shot==1?cyan:red;
                if(wanted){n++;minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);}
                if(shot==0&&cyan || shot==1&&magenta)other++;
            }
            int width=maxX-minX+1,height=maxY-minY+1;
            last="expectedInk="+n+" oppositeInk="+other+" inkBounds="+width+"x"+height+" side="+side;
            // Fail when the sign is side-on, invisible, flipped, or both inks bleed through.
            // Inspect the resulting full PNG to verify glyph identities, not just color.
            if(n<14 || width<9 || height<2 || width<height*1.25 || other>Math.max(3,n/5))return;
            pixels.writeToFile(dir().resolve(GardenSigns.name(shot)+".png").toFile());
        }
        finish("PASS "+GardenSigns.name(shot)+" "+label+" "+last);
    }

    private static void finish(String result) throws Exception {
        Files.writeString(dir().resolve(GardenSigns.name(shot)+".result"),result);
        shot++;start=-1;stableTick=-1;steady=0;sampled=-1;last="waiting for the positioned actor / compiled mesh";
        if(shot!=3)return;
        String flowers=Files.readString(dir().resolve("blocks-flowers.result"));
        var details=new StringBuilder(flowers);boolean pass=flowers.startsWith("PASS");
        for(int i=0;i<3;i++){
            String one=Files.readString(dir().resolve(GardenSigns.name(i)+".result"));
            details.append("; ").append(one);pass&=one.startsWith("PASS");
        }
        Files.writeString(dir().resolve("qa-result.txt"),(pass?"PASS":"FAIL")+" framebuffer suite: "+details);
    }
}
