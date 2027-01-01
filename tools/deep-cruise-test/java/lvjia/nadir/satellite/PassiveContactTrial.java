package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** Two inertial approaches with equal velocity. Ceres has solid faces only a few blocks across. */
final class PassiveContactTrial implements DeepCruiseServer.Trial {
    private static final Celestial TARGET=Celestial.CERES;
    private final ProbeKit kit;
    private final boolean clear;
    private boolean done;
    private double minimum=Double.POSITIVE_INFINITY, maxX=-Double.MAX_VALUE, prop0, minSpeed=Double.POSITIVE_INFINITY;
    private int coast;
    private Vector3d previous, incoming;
    private double crossingRadius=Double.NaN, maxTransverse;

    static PassiveContactTrial launch(ServerSubLevelContainer c,SolarSystem s,boolean clear) {
        var p=body(c,s,TARGET);
        // The tangential control lane is separated from *both* complete hulls (not a bounding-sphere hit).
        var origin=new Vector3d(p.center()).add(-12*2048-26,0,clear?50:0);
        var v=new Vector3d(p.velocity()).add(2048,0,0);
        String script="""
                orbit.fly('freefall')
                os.setComputerLabel('ballistic')
                os.pullEvent('done')
                """;
        return new PassiveContactTrial(ProbeKit.launch(c,s,origin,v,startup(script)),clear);
    }

    private PassiveContactTrial(ProbeKit kit,boolean clear){this.kit=kit; this.clear=clear;}

    @Override public boolean sample(ServerSubLevelContainer c,SolarSystem s,int tick) {
        if(done) return true;
        var state=label(kit);
        if(!state.equals("ballistic")) {check(tick<170,"CC did not start freefall before encounter"); return false;}
        var p=body(c,s,TARGET);
        var ship=s.contact(c,kit.flight().id());
        var rel=ship.center().sub(p.center(),new Vector3d());
        var velocity=ship.velocity().sub(p.velocity(),new Vector3d());
        var v=velocity.length();
        if(incoming==null) incoming=new Vector3d(velocity);
        double cross=Math.hypot(rel.y,rel.z);
        maxTransverse=Math.max(maxTransverse,cross);
        if(previous!=null && previous.x<0 && rel.x>=0 && !Double.isFinite(crossingRadius)) {
            double fraction=-previous.x/(rel.x-previous.x);
            crossingRadius=Math.hypot(Math.fma(fraction,rel.y-previous.y,previous.y),Math.fma(fraction,rel.z-previous.z,previous.z));
        }
        if(Math.abs(rel.x)<150) log("DEEP_CONTACT_NEAR tick=%d lane=%s rel=(%.4f,%.4f,%.4f) velocity=(%.4f,%.4f,%.4f)",tick,clear?"clear":"solid",rel.x,rel.y,rel.z,velocity.x,velocity.y,velocity.z);
        previous=rel;
        if(coast==0) {coast=tick;prop0=kit.flight().power.propulsionConsumed;}
        minimum=Math.min(minimum,rel.length());
        maxX=Math.max(maxX,rel.x);
        minSpeed=Math.min(minSpeed,v);
        check(kit.flight().power.propulsionConsumed==prop0 && kit.flight().jets()==0,"Unexpected freefall thrust");
        if(tick>=285) {
            log("DEEP_CONTACT body=%s lane=%s minimumSampledRange=%.5f maxSignedX=%.5f minRelSpeed=%.5f lastRelSpeed=%.5f crossingRadiusApprox=%.5f finalTransverse=%.5f propulsionJ=%.8f baseline=%b",
                    TARGET.id(),clear?"clear":"solid",minimum,maxX,minSpeed,v,crossingRadius,cross,kit.flight().power.propulsionConsumed-prop0,BASELINE);
            if(clear) check(maxX>2000 && minSpeed>2046 && minimum>40 && crossingRadius>45,"Unobstructed lane was stopped");
            else if(!BASELINE) {
                // The approaching facet is oblique: a glancing hit may retain real tangential
                // motion and later cross the centre's longitude OUTSIDE the body. X alone
                // cannot distinguish this from tunnelling or justify demanding a full stop.
                // The single oblique face preserves the relative tangent. An inelastic
                // departure is perpendicular to the relative velocity lost at impact:
                // vOut·(vIn-vOut)=0. A TOI-weighted drift velocity is not a final velocity.
                // This is independent of the detector's reported normal and body masses.
                double residual=Math.abs(velocity.dot(incoming)-velocity.lengthSquared())/incoming.lengthSquared();
                check(residual<.03,"Retained inward drift after the oblique contact: "+residual);
                check(minSpeed<.92*2048 && (maxX<1 || crossingRadius>2 && maxTransverse>50),
                        "No observable solid contact/deflection: x="+maxX+" v="+minSpeed+" cross="+crossingRadius);
            }
            retire(kit,c,s);
            done=true;
        }
        return done;
    }
}
