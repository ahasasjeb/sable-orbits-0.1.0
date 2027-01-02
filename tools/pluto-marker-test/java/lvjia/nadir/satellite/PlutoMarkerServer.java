package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Private fixture geometry never crosses the Lua interface. Use only with a FRESH test world. */
@EventBusSubscriber(modid = Nadir.ID)
public final class PlutoMarkerServer {
    static final boolean MISSION = Boolean.getBoolean("nadir.marker.mission");
    static final boolean EMPTY = Boolean.getBoolean("nadir.marker.empty");
    static final OrbitalSurveyChecks orbital = new OrbitalSurveyChecks();
    static final boolean CUTOFF = Boolean.getBoolean("nadir.marker.cutoff");
    static int faultTick = -1, releasedTick = -1, recoveryTick = -1;
    static double freefallJ;
    static final String[] CASES = {"diamond", "blue_wool", "filled_square", "line", "short_arm", "tiny", "hidden", "two", "empty"};
    static final Map<BlockPos, BlockState> originals = new HashMap<>();
    static final TreeMap<Long, Vector3d> trace = new TreeMap<>();
    static ServerSubLevel pluto;
    static BlockPos pad;
    static ProbeKit kit;
    static int index = -1, changed = -1, failures;
    static String label = "";
    static final String[] EXPECT = {"diamond", "blue_wool", "not_detected", "not_detected", "not_detected",
            "not_detected", "not_detected", "ambiguous", "not_detected"};
    static double minCharon = 1e9, minGap = 1e9, contactSpeed, prevGap=Double.NaN, firstNormalSpeed;
    static int firstContact=-1, contactSamples, stationaryRun, maxStationaryRun, tightContact, departed=-1, orbitStart=-1;
    static double orbitMin=1e9,orbitMax=-1, orbitTheta, expectedAngle, minLevelDot=1, prevOrbitX=Double.NaN, prevOrbitZ;
    static Vector3d prevLocal;
    static int X=2, Z=-2;
    static boolean everOnPad, reportedTouchdown, reportedAscent;
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) throws IOException {
        var server = event.getServer(); int tick=server.getTickCount();
        if (tick<10) return;
        var level=server.overworld(); var c=SubLevelContainer.getContainer(level); var solar=Nadir.system(level,c);
        if (kit==null) {
            check(PlanetaryWorld.isSurface(level)&&Nadir.COMPUTERS,"Run in genuine planetary preset with CC.");
            solar.generate(c);
            pluto=solar.find(c,Celestial.PLUTO);
            var center=pluto.getPlot().getCenterBlock(); pad=center.above(Celestial.PLUTO.solidRadius());
            // A player-built prepared, sturdy pad, not a floating shape in a fake scene.
            // Real Pluto relief can cut 1–3 cells below the outer cube: backfill only
            // the relief under this cooperative pad, preserving all surrounding terrain.
            check(!level.getBlockState(pad.below(4)).isAir(), "Pluto subsurface missing");
            for (int x=-8;x<=8;x++) for (int z=-5;z<=5;z++) {
                for (int y=-3;y<=0;y++) {
                    var tile=pad.offset(x,y,z);
                    if (y==0 || level.getBlockState(tile).isAir()) level.setBlockAndUpdate(tile,Blocks.ANDESITE.defaultBlockState());
                }
            }
            var P=solar.contact(c,pluto.getUniqueId());
            var worldUp=pluto.logicalPose().orientation().transform(new Vector3d(0,1,0));
            if(MISSION) {
                X=1; Z=-1; scene(level, EMPTY?2:0); // wrong filled silhouette vs real off-centre cross
                worldUp.negate(); // initial view is the OPPOSITE face; initial overhead cannot find it
            }
            var origin=new Vector3d(P.center()).fma(57,worldUp);
            String resource=CUTOFF?"marker_cutoff":MISSION?"marker_mission":"marker_survey";
            try(var src=Objects.requireNonNull(PlutoMarkerServer.class.getResourceAsStream("/nadir_validation/"+resource+".lua"))) {
                kit=ProbeKit.launch(c,solar,origin,new Vector3d(P.velocity()),new String(src.readAllBytes(),StandardCharsets.UTF_8));
            }
            changed=tick;
            LogUtils.getLogger().info("PLUTO_MARKER_START mode={} face=up surfaceWidth={} radius={} origin={} padLocalOffset={}/{}",
                    resource,Celestial.PLUTO.width(),P.radius(),origin,X,Z);
            server.tickRateManager().requestGameToSprint(MISSION?36000:12500);
        }
        var craft=solar.contact(c,kit.flight().id());
        var charon=solar.contact(c,solar.find(c,Celestial.CHARON).getUniqueId());
        double moonClear=craft.center().distance(charon.center())-craft.radius()-charon.radius();
        minCharon=Math.min(minCharon,moonClear);
        check(minCharon>0,"Charon safety shell reached: "+minCharon);
        var now=kit.computer().getLabel();
        if (now==null) now="";
        check(!now.startsWith("ERROR:"),"onboard error "+now);
        if(!now.equals(label)){
            LogUtils.getLogger().info("PLUTO_MARKER_LABEL tick={} {}",tick,now); label=now;
            if (MISSION && now.equals("pluto:touchdown")) reportedTouchdown=true;
            if (MISSION && now.equals("pluto:ascent")) {
                check(reportedTouchdown,"automatic lift without acknowledged surface dwell");
                reportedAscent=true;
            }
            if (MISSION && now.equals("pluto:orbit")) check(EMPTY?!everOnPad:reportedAscent,"reported orbit without expected mission outcome");
            if (MISSION && (now.startsWith("pluto:candidate:") || now.startsWith("pluto:descent:"))) {
                var exposure=now.split(":"); int id=Integer.parseInt(exposure[2]);
                savePhoto("mission-"+exposure[1],id,kit.flight().camera.status(id));
            }
        }
        if(CUTOFF) {
            var flight=kit.flight();
            if (faultTick<0 && now.equals("arm_dc_fault")) {
                check(flight.plutoBerth!=null,"no active berth to cut");
                double initial=flight.power.charge;
                // Explicit electrical failure injection via the real bus, never a velocity or guidance write.
                check(initial>5 && flight.power.spend(initial) && flight.power.charge==0,"DC fault not applied");
                faultTick=tick;
                LogUtils.getLogger().info("PLUTO_CUTOFF_FAULT tick={} preFaultJ={} postFaultJ={}",tick,initial,flight.power.charge);
                kit.computer().queueEvent("qa_dc_fault",new Object[]{});
            }
            if (now.equals("cutoff_verified") && recoveryTick<0) {
                if (releasedTick<0) {releasedTick=tick;freefallJ=flight.power.propulsionConsumed;}
                check(flight.plutoBerth==null && flight.mode().equals("freefall"),"stale program retook controls");
                check(flight.lastForce.lengthSquared()==0 && flight.jets()==0 && flight.power.propulsionConsumed==freefallJ,
                        "propulsion during the powered-off control state");
                if(tick-releasedTick>=60) {
                    // Test power restoration to prove ordinary costed pilot control is available again.
                    flight.power.restore(32); recoveryTick=tick;
                    kit.computer().queueEvent("qa_dc_restore",new Object[]{});
                }
            }
            if (now.equals("pilot_verified")) {
                check(recoveryTick>=0 && flight.plutoBerth==null && flight.mode().equals("coast"),"pilot did not regain authority");
                LogUtils.getLogger().info("PLUTO_CUTOFF_PASS faultTick={} freefallObserved={} zeroThrustThrough={} pilotRestored={} chargeAfterCoast={}",
                        faultTick,releasedTick,recoveryTick,tick,flight.power.charge);
                server.halt(false);
            }
            check(tick<800,"onboard cutoff sequence timed out: "+now); return;
        }
        if(MISSION) {
            var ship=(ServerSubLevel)c.getSubLevel(kit.flight().id());
            orbital.tick(level.getGameTime(),pluto,ship,kit.flight());
            if (now.equals("pluto:orbit")) orbital.verify(kit,EMPTY);
            if (EMPTY && now.equals("pluto:orbit")) {
                check(!reportedAscent && !reportedTouchdown && !everOnPad, "unmarked run attempted a landing");
                LogUtils.getLogger().info("PLUTO_SWEEP_EMPTY_PASS minCharonClearance={}",minCharon);
                server.saveEverything(false,true,true);server.halt(false);
            } else if(mission(c,solar,tick,craft.center(),craft.velocity())) {server.saveEverything(false,true,true);server.halt(false);}
            return;
        }
        trace.put(level.getGameTime(), padWorld());
        if(trace.size()>3600) trace.pollFirstEntry();
        if(index==-1&&now.equals("ready")) next(level,tick);
        else if(index>=0 && now.startsWith("r"+index+":")){
            int id=Integer.parseInt(now.split(":")[1]); var status=kit.flight().camera.status(id);
            savePhoto(CASES[index],id,status);
            var fields=now.split(":"); boolean good=EXPECT[index].equals(fields[2]); double err=-1;
            if(index<=1 && fields.length==5) {
                var truth=trace.get(((Number)status.get("tick")).longValue()); check(truth!=null,"missing shutter timestamp");
                var ray=new Vector3d(truth).sub(vec(status.get("eye")));
                double k=96/Math.tan(Math.toRadians(((Number)status.get("horizontalFov")).doubleValue()/2))/ray.dot(vec(status.get("forward")));
                double px=96+k*ray.dot(vec(status.get("right"))), py=96-k*ray.dot(vec(status.get("up")));
                err=Math.hypot(px-Double.parseDouble(fields[3]),py-Double.parseDouble(fields[4])); good &= err<3;
            }
            if(!good) failures++;
            LogUtils.getLogger().info("PLUTO_MARKER_PHOTO case={} id={} tick={} expected={} observed={} centreErrorPixels={} pass={}",
                    CASES[index],id,status.get("tick"),EXPECT[index],fields[2],err,good);
            if(index+1>=CASES.length){
                LogUtils.getLogger().info("PLUTO_MARKER_SURVEY_FINISHED cases={} failures={} minCharonClearance={}",CASES.length,failures,minCharon);
                check(failures==0, failures+" optical assertions failed (see labelled PNGs)");
                LogUtils.getLogger().info("PLUTO_MARKER_SURVEY_PASS"); server.saveEverything(false,true,true);server.halt(false);
            } else next(level,tick);
        }
        check(tick-changed<1800,"survey timed out at "+index+" label="+now);
    }
    static void savePhoto(String filename,int id,Map<String,Object> status) throws IOException {
        var file=Path.of("marker-evidence",filename+".png"); Files.createDirectories(file.getParent());
        try(var stream=Files.newOutputStream(file)){
            for(int i=1;i<=((Number)status.get("chunks")).intValue();i++) stream.write(kit.flight().camera.read(id,i));
        }
    }
    static void next(ServerLevel l,int tick) { index++; scene(l,index); changed=tick; kit.computer().queueEvent("qa_pluto_expose",new Object[]{index}); }
    static void put(ServerLevel l,int x,int y,int z,Block b) {
        var p=pad.offset(x,y,z); originals.computeIfAbsent(p,l::getBlockState); l.setBlockAndUpdate(p,b.defaultBlockState());
    }
    static void plus(ServerLevel l, int cx,int cz,Block b,int radius,boolean shortArm) {
        for(int k=-radius;k<=radius;k++){if(k!=radius||!shortArm)put(l,cx+k,0,cz,b);put(l,cx,0,cz+k,b);}
    }
    static void scene(ServerLevel l,int test) {
        originals.forEach(l::setBlockAndUpdate); originals.clear();
        switch(test){
            case 0,1 -> plus(l,X,Z,test==0?Blocks.DIAMOND_BLOCK:Blocks.BLUE_WOOL,2,false);
            case 2 -> {for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)put(l,X+x,0,Z+z,Blocks.BLUE_WOOL);}
            case 3 -> {for(int x=-2;x<=2;x++)put(l,X+x,0,Z,Blocks.DIAMOND_BLOCK);}
            case 4 -> plus(l,X,Z,Blocks.BLUE_WOOL,2,true);
            case 5 -> plus(l,X,Z,Blocks.DIAMOND_BLOCK,1,false);
            case 6 -> {plus(l,X,Z,Blocks.BLUE_WOOL,2,false);for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)put(l,X+x,1,Z+z,Blocks.STONE);}
            case 7 -> {plus(l,-5,0,Blocks.BLUE_WOOL,2,false);plus(l,5,0,Blocks.DIAMOND_BLOCK,2,false);}
            case 8 -> {}
            default -> throw new IllegalArgumentException();
        }
    }
    static Vector3d padWorld() {
        var p=pad.offset(X,0,Z);
        return OrbitalSpace.global(pluto,pluto.logicalPose().transformPosition(new Vector3d(p.getX()+.5,p.getY()+1.,p.getZ()+.5)));
    }
    static Vector3d vec(Object object) {
        var v=(Map<?,?>)object;
        return new Vector3d(((Number)v.get("x")).doubleValue(),((Number)v.get("y")).doubleValue(),((Number)v.get("z")).doubleValue());
    }
    static void check(boolean yes,String why) {if(!yes) throw new IllegalStateException(why);}
    static boolean mission(ServerSubLevelContainer c,SolarSystem s,int t, Vector3d ship,Vector3d speed) {
        // Observe the *physical* hull against the designated stationary pad. Nothing here commands the craft.
        var body=(ServerSubLevel)c.getSubLevel(kit.flight().id());
        var center=Celestial.center(pluto,pluto.logicalPose());
        var p=ship.sub(padWorld(),new Vector3d()); pluto.logicalPose().orientation().transformInverse(p);
        // Individual block collision-shape boxes, not sphere radius nor claimed software state.
        var gravityUp=pluto.logicalPose().orientation().transform(new Vector3d(0,1,0));
        var anchor=body.getPlot().getCenterBlock();
        double gap=1000;
        var observer=Celestial.center(body,body.logicalPose());
        for(var delta:new int[][]{{0,0},{-1,0},{1,0},{0,1}}){
            var b=anchor.offset(delta[0],0,delta[1]); var state=body.getLevel().getBlockState(b);
            for(var box:state.getCollisionShape(body.getLevel(),b).toAabbs())
             for(double x:new double[]{box.minX,box.maxX}) for(double y:new double[]{box.minY,box.maxY}) for(double z:new double[]{box.minZ,box.maxZ}) {
                var local=new Vector3d(b.getX()+x-anchor.getX()-.5,b.getY()+y-anchor.getY()-.5,b.getZ()+z-anchor.getZ()-.5);
                body.logicalPose().orientation().transform(local);
                gap=Math.min(gap,local.add(observer).sub(padWorld()).dot(gravityUp));
             }
        }
        double surfaceSpeed=prevLocal==null?Double.NaN:p.distance(prevLocal)*20.;
        // The orbital scan now visits the far side: the opposite hemisphere is
        // not above this pad even when its projected X/Z happen to match.
        boolean abovePad=p.y>=-.25&&Math.abs(p.x)<2.5&&Math.abs(p.z)<2.5;
        if(abovePad) minGap=Math.min(minGap,gap);
        boolean atPad=abovePad&&Math.abs(gap)<=.06;
        if (abovePad && Math.abs(gap)<.008 && surfaceSpeed<.3) tightContact++;
        if(atPad){
            everOnPad=true; contactSamples++;
            if(firstContact<0){firstContact=t;contactSpeed=surfaceSpeed;firstNormalSpeed=Double.isNaN(prevGap)?0:Math.max(0,(prevGap-gap)*20);
              LogUtils.getLogger().info("PLUTO_MARKER_FIRST_CONTACT tick={} gap={} relativeSurfaceSpeed={} closingNormal={} horizontalOffset={}",
                    t,gap,contactSpeed,firstNormalSpeed,Math.hypot(p.x,p.z));}
        }
        stationaryRun=atPad&&surfaceSpeed<=.55?stationaryRun+1:0; maxStationaryRun=Math.max(maxStationaryRun,stationaryRun);
        if(everOnPad&&departed<0&&gap>=5) departed=t;
        double range=ship.distance(center);
        if(label.equals("pluto:orbit") && departed>=0) {
            if(orbitStart<0) orbitStart=t;
            // Observe only settled periods, not the transfer onto that orbit.
            if(t-orbitStart>500) {
                orbitMin=Math.min(orbitMin,range);orbitMax=Math.max(orbitMax,range);
                check(pluto.getUniqueId().equals(kit.flight().target()) && "orbit".equals(kit.flight().mode()), "lost Pluto orbit command");
                var r=ship.sub(center,new Vector3d()).rotateY(kit.flight().node).rotateX(kit.flight().inclination);
                double mu=lvjia.nadir.universe.OrbitMath.SOLAR_G*(pluto.getMassTracker().getMass()+body.getMassTracker().getMass());
                expectedAngle += Math.sqrt(mu/(range*range*range))/20.;
                if(Double.isFinite(prevOrbitX)) orbitTheta+=Math.atan2(prevOrbitX*r.z-prevOrbitZ*r.x,prevOrbitX*r.x+prevOrbitZ*r.z);
                prevOrbitX=r.x; prevOrbitZ=r.z;
                var up=body.logicalPose().orientation().transform(new Vector3d(0,1,0));
                minLevelDot=Math.min(minLevelDot,up.y);
            }
            if(t-orbitStart>6500){
                LogUtils.getLogger().info("PLUTO_MARKER_MISSION_FINISHED touchdown={} approachSpeed={} normalSpeed={} stationaryTicks={} departure={} range={}/{} angle={} expectedAngle={} tightContactTicks={} minLevelUp={} minCharonClearance={}",
                        firstContact,contactSpeed,firstNormalSpeed,maxStationaryRun,departed,orbitMin,orbitMax,orbitTheta,expectedAngle,tightContact,minLevelDot,minCharon);
                check(firstContact>=0 && firstNormalSpeed<=1.0 && contactSpeed<=1.6,"not a soft touchdown");
                check(reportedTouchdown && reportedAscent,"ROM did not finish landing cycle");
                check(tightContact>=10,"no resolved physical surface contact");
                check(maxStationaryRun>=80,"insufficient stationary surface interval");
                check(orbitMin>35 && orbitMax-orbitMin<Math.max(12,.15*orbitMin) && orbitTheta>expectedAngle*.5 && orbitTheta<expectedAngle*1.5,"orbit not sustained");
                check(minCharon>2,"insufficient Charon margin");
                check(minLevelDot>.97,"hull not level in the settled orbit");
                LogUtils.getLogger().info("PLUTO_MARKER_MISSION_PASS"); return true;
            }
        }
        if (kit.flight().plutoBerth!=null && gap<.3 && abovePad && t%25==0) {
            var stats=kit.flight().plutoBerth.status(body,c.physicsSystem().getPipeline());
            // This query is observer-side only. Acceptance still comes from independent block boxes.
            var n=pluto.logicalPose().orientation().transform(new Vector3d(0,1,0));
            double lensAlignment=-n.dot(body.logicalPose().orientation().transform(new Vector3d(0,0,-1)));
            LogUtils.getLogger().info("PLUTO_MARKER_CONTACT_DIAGNOSTIC t={} physicalGap={} finiteDiffSpeed={} faceAlignment={} controllerStage={} rawGap={} rawSpeed={} rawOffset={} stationaryRun={} tightContact={}",t,gap,surfaceSpeed,lensAlignment,
                    stats.get("stage"),stats.get("contactGap"),stats.get("surfaceSpeed"),stats.get("offset"),stationaryRun,tightContact);
        }
        prevGap=gap;prevLocal=p;
        if(t%250==0) LogUtils.getLogger().info("PLUTO_MARKER_SAMPLE tick={} mount={} range={} padLateral={} gap={} moonMin={} flight={} label={}",t,
                kit.flight().power.charge,range,Math.hypot(p.x,p.z),gap,minCharon,kit.flight().mode(),label);
        check(t<35000,"mission timed out: "+label+" minGap="+minGap+" firstContact="+firstContact); return false;
    }
}
