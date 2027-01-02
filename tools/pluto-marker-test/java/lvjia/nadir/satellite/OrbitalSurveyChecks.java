package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.universe.Celestial;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static lvjia.nadir.satellite.PlutoMarkerServer.check;
import static lvjia.nadir.satellite.PlutoMarkerServer.vec;

/** Test-only independent observer. No pose writes, synthetic camera frames, callbacks into
 * guidance, or use of the flight controller's own pass/arc/alignment estimates. */
final class OrbitalSurveyChecks {
    private record Sample(Vector3d center, Vector3d direction, double radius, double transverseSpeed, double nadirDot) {}
    private final TreeMap<Long,Sample> trace = new TreeMap<>();
    private final ArrayList<Vector3d> bearings = new ArrayList<>();
    private Vector3d lastLocal;
    private long lastPhoto = -1, lastSurvey = -1, lastReview = -1, minInterval = Long.MAX_VALUE;
    private int seenId, markedPhotos;
    private double minShotAlignment=1, minSpeed=Double.POSITIVE_INFINITY, minRadius=Double.POSITIVE_INFINITY;
    private double maxRadius, minTrackedAlignment=1, measuredSweep, minSeparation=180;
    private boolean finished, savedVisibleFace, savedInclined;

    void tick(long time, ServerSubLevel planet, ServerSubLevel ship, Satellite flight) throws IOException {
        var center=Celestial.center(planet,planet.logicalPose());
        var rel=Celestial.center(ship,ship.logicalPose()).sub(center);
        var forward=ship.logicalPose().orientation().transform(new Vector3d(0,0,-1));
        double radius=rel.length();
        double nadirDot=-forward.dot(rel)/radius;
        var local=new Quaterniond(planet.logicalPose().orientation()).transformInverse(rel);
        var direction=new Vector3d(local).normalize();
        double tangential=0;
        if (lastLocal!=null) {
            var step=new Vector3d(local).sub(lastLocal);
            tangential=step.fma(-step.dot(direction),direction).length()*20;
        }
        lastLocal=local;
        trace.put(time,new Sample(center,direction,radius,tangential,nadirDot));
        while(trace.size()>1800) trace.pollFirstEntry();
        var latest=flight.camera.printable();
        if(latest==null) return;
        for(int id=seenId+1;id<=latest.getInt("id");id++) {
            Map<String,Object> photo=flight.camera.status(id);
            var t=((Number)photo.get("tick")).longValue();
            var observer=trace.get(t);
            check(observer!=null,"missing physical sample at shutter tick "+t);
            check(lastPhoto<0 || t-lastPhoto>=20,"tick-level shutter activity: "+lastPhoto+" -> "+t);
            lastPhoto=t; seenId=id;
            // Review uses a different FOV in a low berth. Check the real recorded survey
            // exposures; never count UI notifications or failed attempts as photographs.
            double fov=((Number)photo.get("horizontalFov")).doubleValue();
            if(Math.abs(fov-34)>.01) {
                check(lastReview<0 || t-lastReview>=40,"tick-level review burst at "+t);
                LogUtils.getLogger().info("PLUTO_REVIEW_SHUTTER id={} tick={} fov={}",id,t,fov);
                lastReview=t; continue;
            }
            check(!finished,"fresh survey shot after review began");
            var sight=observer.center.sub(vec(photo.get("eye")),new Vector3d()).normalize();
            var alignment=vec(photo.get("forward")).dot(sight);
            minShotAlignment=Math.min(minShotAlignment,alignment);
            minRadius=Math.min(minRadius,observer.radius); maxRadius=Math.max(maxRadius,observer.radius);
            minSpeed=Math.min(minSpeed,observer.transverseSpeed);
            if(lastSurvey>=0) {
                minInterval=Math.min(minInterval,t-lastSurvey);
                minSeparation=Math.min(minSeparation,degrees(bearings.getLast(),observer.direction));
                var prev=bearings.getLast();
                var segment=trace.subMap(lastSurvey,false,t,true);
                check(segment.size()==t-lastSurvey,"flight trace gap between exposures");
                for(var sample:segment.values()) {
                    measuredSweep+=degrees(prev,sample.direction);
                    minTrackedAlignment=Math.min(minTrackedAlignment,sample.nadirDot);
                    prev=sample.direction;
                }
            }
            if (bearings.isEmpty()) PlutoMarkerServer.savePhoto("moving-01-farside",id,photo);
            if (!savedVisibleFace && observer.direction.y>.9) {
                PlutoMarkerServer.savePhoto("moving-02-near-pad-hemisphere",id,photo);savedVisibleFace=true;
            }
            if (!savedInclined && Math.abs(observer.direction.z)>.86) {
                PlutoMarkerServer.savePhoto("moving-03-inclined",id,photo);savedInclined=true;
            }
            lastSurvey=t;bearings.add(observer.direction);
            if(observer.direction.y>.5) markedPhotos++;
            LogUtils.getLogger().info("PLUTO_SWEEP_SHUTTER id={} tick={} xyz={}/{}/{} range={} tanSpeed={} nadirDot={}",
                    id,t,observer.direction.x,observer.direction.y,observer.direction.z,observer.radius,observer.transverseSpeed,alignment);
        }
    }

    private static double degrees(Vector3d a,Vector3d b) {
        return Math.toDegrees(Math.atan2(a.cross(b,new Vector3d()).length(),Math.clamp(a.dot(b),-1,1)));
    }

    void verify(ProbeKit kit,boolean empty) throws IOException {
        if(finished) return;
        // The real CC program's ordinary text log records the distinction between
        // nominating a task and servicing it later. This is not used by the flight code.
        String text;
        try(var channel=kit.computer().createRootMount().openFile("qa-mission.log",Set.of(StandardOpenOption.READ));
            var in=Channels.newInputStream(channel)) { text=new String(in.readAllBytes(),StandardCharsets.UTF_8); }
        int done=text.indexOf("PLUTO survey_end "), first=text.indexOf("PLUTO candidate "),
                review=text.indexOf("PLUTO review "), descent=text.indexOf("PLUTO descent ");
        check(done>=0,"ROM never finished moving survey");
        check(review<0 || review>done,"review interrupted the orbital survey");
        if(empty) {
            check(descent<0 && text.contains("PLUTO no_marker "),"unmarked scene initiated a landing");
        } else {
            check(first>=0 && first<done && review>done && descent>review,
                    "missing separate survey, enqueue, reinspection, and descent");
        }
        double spread=0;
        for(var a:bearings) for(var b:bearings) {
            var normal=a.cross(b,new Vector3d());
            for(var c:bearings) spread=Math.max(spread,Math.abs(normal.dot(c)));
        }
        LogUtils.getLogger().info("PLUTO_SWEEP_VERIFY empty={} shots={} minInterval={} minBetweenShotsDegrees={} physicalArcDegrees={} independent3dSpread={} radiusMinMax={}/{} minTangentialSpeed={} minShotDot={} minBetweenShotsDot={} viewsOfMarkedHemisphere={} queued={} reviewed={}",
                empty,bearings.size(),minInterval,minSeparation,measuredSweep,spread,minRadius,maxRadius,minSpeed,
                minShotAlignment,minTrackedAlignment,markedPhotos,first>=0,review>=0);
        check(bearings.size()>=12 && bearings.size()<=64,"unexpected number of actual survey photographs");
        check(minInterval>=80 && minSeparation>12,"shots too frequent or repeated the same ground footprint");
        check(bearings.getFirst().y<-.65 && markedPhotos>=2,"mark was visible at spawn or opposite hemisphere never photographed");
        check(measuredSweep>=620 && spread>.8,"not two physically distinct sweeps around Pluto");
        check(minRadius>48 && maxRadius-minRadius<12 && minSpeed>1.8,"hover/unsafe radius masquerading as moving survey");
        check(minShotAlignment>.995 && minTrackedAlignment>.98,"lens lost Pluto during the moving survey");
        finished=true;
    }
}
