package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import java.util.Locale;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** An unselected moving obstruction in a previously established straight-line cruise; same-speed clear control. */
final class TransitGuardTrial implements DeepCruiseServer.Trial {
    private static final Celestial BODY=Celestial.MERCURY;
    private final ProbeKit kit;
    private final boolean clear;
    private double minSpeed=Double.POSITIVE_INFINITY, minGap=Double.POSITIVE_INFINITY, firstBrake=Double.NaN;
    private double nearestSpeed;
    private boolean done;

    static TransitGuardTrial launch(ServerSubLevelContainer c,SolarSystem s,boolean clear) {
        var p=body(c,s,BODY);
        var origin=new Vector3d(p.center()).add(-21_000,0,clear?600:0);
        var v=new Vector3d(p.velocity()).add(512,0,0);
        var script=String.format(Locale.ROOT,"""
                assert(orbit.isOnboard())
                orbit.setAvoidance(true)
                orbit.fly('velocity', %.15f, %.15f, %.15f)
                os.setComputerLabel('transit')
                os.pullEvent('verified_transit')
                orbit.fly('velocity',0,0,0)
                os.pullEvent('done')
                """,v.x,v.y,v.z);
        return new TransitGuardTrial(ProbeKit.launch(c,s,origin,v,startup(script)),clear);
    }
    private TransitGuardTrial(ProbeKit kit,boolean clear) { this.kit=kit;this.clear=clear; }
    @Override public boolean sample(ServerSubLevelContainer c,SolarSystem solar,int tick) {
        if(done) return true;
        var state=label(kit);
        if(!state.equals("transit")) {check(tick<180,"Failed to start transit");return false;}
        var ship=solar.contact(c,kit.flight().id());var body=body(c,solar,BODY);
        double gap=ship.center().distance(body.center())-ship.radius()-body.radius();
        double speed=ship.velocity().distance(body.velocity());
        minSpeed=Math.min(minSpeed,speed);
        if(gap<minGap) {minGap=gap;nearestSpeed=speed;}
        if(Double.isNaN(firstBrake)&&speed<490) firstBrake=gap;
        if(tick>=2000) {
            if(clear) check(minSpeed>500 && minGap>450,"Incorrectly braking on distant clear transit: "+minSpeed+" at "+minGap);
            else {
                // The old four-second alarm sees nothing until ~2,048 blocks. Taking
                // 22 blocks/s off this cruise *before* then proves the new approach policy intervened.
                check(firstBrake>2400 && minSpeed<260, "No anticipatory braking: startGap="+firstBrake+" minSpeed="+minSpeed);
                check(minGap>-.5 || nearestSpeed<15, "Still entered the envelope at speed "+nearestSpeed);
            }
            log("DEEP_TRANSIT body=%s lane=%s initialSpeed=512 firstBrakeGap=%.5f nearestGap=%.5f nearestSpeed=%.5f minSpeed=%.5f",
                    BODY.id(),clear?"clear":"obstructed",firstBrake,minGap,nearestSpeed,minSpeed);
            retire(kit,c,solar);done=true;
        }
        return done;
    }
}
