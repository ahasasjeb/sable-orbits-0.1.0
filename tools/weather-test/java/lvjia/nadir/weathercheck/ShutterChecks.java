package lvjia.nadir.weathercheck;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.imaging.Camera;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.imaging.device.CameraBlock;
import lvjia.nadir.imaging.device.CameraDevices;
import lvjia.nadir.imaging.device.CameraEntity;
import lvjia.nadir.imaging.scene.CameraPose;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import lvjia.nadir.world.PlanetDaylight;
import lvjia.nadir.world.PlanetTravel;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.world.level.biome.Biome;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import net.minecraft.server.level.ServerLevel;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import static lvjia.nadir.weathercheck.WeatherCommands.check;

/** A registered camera block and a second independent album at exactly the same lens pose/tick. */
final class ShutterChecks {
    private static final int WIDTH=256, HEIGHT=144;
    private record Lens(BlockPos pos, Direction facing, double yaw, double pitch, double roll) {}
    private record Pair(Celestial body, boolean above, Camera device, int storm, Camera reference, int clear) {}
    private static final List<Pair> PENDING=new ArrayList<>();
    private static int[] venusBelow, venusAbove;

    private static Vector3d axis(Direction d) { return new Vector3d(d.getStepX(), d.getStepY(), d.getStepZ()); }

    private static Lens earthView(ServerLevel level, ServerSubLevel body) {
        var c=body.getPlot().getCenterBlock();
        Lens best=null;
        double bestSun=-2;
        for(var frame:SurfaceFrame.values()) for(int a:new int[]{-28,28}) for(int b:new int[]{-28,28}) {
            var start=c.relative(frame.up,Celestial.EARTH.width()/2+21).relative(frame.east,a).relative(frame.south,b);
            var ground=PlanetTravel.top(level,start,frame.up,60);
            if(ground==null || level.getBiome(ground).value().getPrecipitationAt(new BlockPos(0,70,0))!=Biome.Precipitation.RAIN) continue;
            var pos=ground.relative(frame.up,6);
            var relative=pos.subtract(c);
            if(SurfaceFrame.component(frame.up,relative.getX(),relative.getY(),relative.getZ())>Celestial.EARTH.width()/2+19) continue;
            double day=Math.cos(PlanetDaylight.sensorAngle(level,ground,1));
            if(day<=bestSun) continue;
            var right=axis(frame.east);
            var back=axis(frame.south).mul(Math.cos(.49)).fma(Math.sin(.49),axis(frame.up));
            var up=back.cross(right,new Vector3d());
            var euler=new Quaterniond().setFromNormalized(new Matrix3d(right,up,back)).getEulerAnglesYXZ(new Vector3d());
            best=new Lens(pos,Direction.NORTH,-Math.toDegrees(euler.y),Math.toDegrees(euler.x),Math.toDegrees(euler.z));
            bestSun=day;
        }
        check(best!=null,"No open wet landscape for Earth camera");
        return best;
    }

    static void expose(ServerLevel level,ServerSubLevel body,Celestial type) {
        var c=body.getPlot().getCenterBlock();
        int half=type.width()/2;
        if(type==Celestial.EARTH) { expose(level,type,earthView(level,body),false); return; }
        if(type==Celestial.VENUS) {
            // Trace parallel upward rays on nearby columns at the *same tick*, without either device blocking the other.
            expose(level,type,new Lens(c.above(half+1).east(3),Direction.UP,0,0,0),false);
            expose(level,type,new Lens(c.above(half+7).west(3),Direction.UP,0,0,0),true);
        } else {
            expose(level,type,new Lens(c.above(half+3),Direction.DOWN,0,0,0),false);
        }
    }

    private static void expose(ServerLevel level,Celestial type,Lens lens,boolean above) {
        var p=lens.pos;
        level.setBlock(p,CameraDevices.CAMERA.get().defaultBlockState().setValue(CameraBlock.FACING,lens.facing),18);
        var eye=(CameraEntity)level.getBlockEntity(p);
        var pose=CameraPose.of(level,p,lens.facing,lens.yaw,lens.pitch,lens.roll);
        var actual=eye.camera();
        int storm=eye.capture(CameraFrame.Band.OPTICAL,WIDTH,HEIGHT,70,lens.yaw,lens.pitch,lens.roll);
        // Independent control lens: no cooldown bypass and no second server tick to move the planet/clouds.
        var reference=new Camera();
        float rain=level.getRainLevel(1), thunder=level.getThunderLevel(1);
        int clear;
        try {
            level.setRainLevel(0);level.setThunderLevel(0);
            clear=reference.capture(level,pose,CameraFrame.Band.OPTICAL,WIDTH,HEIGHT,70);
        } finally {
            level.setRainLevel(rain);level.setThunderLevel(thunder);
        }
        PENDING.add(new Pair(type,above,actual,storm,reference,clear));
    }

    private static int[] pixels(Camera camera,int id,String name) throws IOException {
        var png=new ByteArrayOutputStream();
        int chunks=(int)camera.status(id).get("chunks");
        for(int i=1;i<=chunks;i++)png.writeBytes(camera.read(id,i));
        var folder=System.getProperty("nadir.weatherPhotos");
        if (folder!=null) {
            var dir=java.nio.file.Path.of(folder);
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Files.write(dir.resolve(name+".png"),png.toByteArray());
        }
        var img=ImageIO.read(new ByteArrayInputStream(png.toByteArray()));
        check(img!=null && img.getWidth()==WIDTH && img.getHeight()==HEIGHT,"Invalid camera PNG");
        return img.getRGB(0,0,WIDTH,HEIGHT,null,0,WIDTH);
    }

    private static double luminance(int p) { return .299*(p>>16&255)+.587*(p>>8&255)+.114*(p&255); }
    private static double contrast(int[] rgb,int p) {
        return luminance(rgb[p])-(luminance(rgb[p-2])+luminance(rgb[p+2])+luminance(rgb[p-2*WIDTH])+luminance(rgb[p+2*WIDTH]))*.25;
    }

    private static boolean hasLandscape(int[] pixels) {
        // The CPU renderer uses flat block colours. A hillside can have very few distinct colours;
        // require distributed strong edges, not a colour count that rejects valid terrain.
        int rowsWithEdges=0;
        for (int y=0;y<HEIGHT;y++) {
            int edges=0;
            for (int x=1;x<WIDTH;x++) if(Math.abs(luminance(pixels[y*WIDTH+x])-luminance(pixels[y*WIDTH+x-1]))>14) edges++;
            if(edges>=3) rowsWithEdges++;
        }
        return rowsWithEdges>HEIGHT/4;
    }

    static boolean done() {
        try {
            for (var it=PENDING.iterator();it.hasNext();) {
                var pair=it.next();
                var wet=pair.device.status(pair.storm);var clear=pair.reference.status(pair.clear);
                if (!wet.get("stage").equals("ready") || !clear.get("stage").equals("ready")) return false;
                check(wet.get("tick").equals(clear.get("tick")) && wet.get("eye").equals(clear.get("eye")) && wet.get("forward").equals(clear.get("forward")),"A/B exposures differ in pose or tick");
                String name=pair.body.id()+(pair.above ? "-above" : "");
                int[] a=pixels(pair.device,pair.storm,name+"-storm"), b=pixels(pair.reference,pair.clear,name+"-clear");
                int diff=0;
                for (int i=0;i<a.length;i++) if(a[i]!=b[i]) diff++;
                check(pair.body==Celestial.EARTH ? diff>4 : diff==0,"Unexpected optical change on "+pair.body+": "+diff);
                if(pair.body==Celestial.EARTH) check(hasLandscape(b),"Earth control lens does not see a landscape");
                if(pair.body==Celestial.VENUS) { if(pair.above) venusAbove=b; else venusBelow=b; }
                LogUtils.getLogger().info("WEATHER_SHUTTER view={} tick={} pixels={} changed={}",name,wet.get("tick"),a.length,diff);
                it.remove();
            }
            if(venusAbove!=null && venusBelow!=null) {
                int above=0, matched=0;
                for(int y=2;y<HEIGHT-2;y++) for(int x=2;x<WIDTH-2;x++) {
                    int i=y*WIDTH+x;
                    if(contrast(venusAbove,i)>40) { above++; if(contrast(venusBelow,i)>20) matched++; }
                }
                check(above>16 && matched*10<above,"Stars visible through permanent cloud, or invalid above-cloud control: "+matched+"/"+above);
                LogUtils.getLogger().info("WEATHER_VENUS_SKY contrasted points above={} matching below={}",above,matched);
                venusAbove=null;venusBelow=null;
            }
            return true;
        } catch(IOException e) { throw new UncheckedIOException(e); }
    }
}
