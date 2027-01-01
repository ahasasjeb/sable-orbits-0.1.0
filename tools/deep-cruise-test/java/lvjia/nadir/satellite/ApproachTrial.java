package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** A moving giant approached on the player's explicit rendezvous command, with a bounded starting speed. */
final class ApproachTrial implements DeepCruiseServer.Trial {
    private final ProbeKit kit;
    private final Celestial type;
    private double minimum=Double.POSITIVE_INFINITY, peak, speedAt100=Double.NaN, speedAt10=Double.NaN;
    private int settled;
    private boolean done;

    static ApproachTrial launch(ServerSubLevelContainer c, SolarSystem s, Celestial target) {
        var p=body(c,s,target);
        var origin=new Vector3d(p.center()).add(-39_500,0,0);
        var velocity=new Vector3d(p.velocity()).add(512,0,0);
        String script="""
                orbit.setAvoidance(true)
                orbit.fly('rendezvous','%s',512)
                assert(orbit.plan().cruiseSpeed==512,'unexpected cruise')
                os.setComputerLabel('approach')
                os.pullEvent('verified_approach')
                """.formatted(target.id());
        return new ApproachTrial(ProbeKit.launch(c,s,origin,velocity,startup(script)),target);
    }

    private ApproachTrial(ProbeKit kit,Celestial type) { this.kit=kit; this.type=type; }

    @Override public boolean sample(ServerSubLevelContainer c, SolarSystem s, int tick) {
        if(done) return true;
        var state=label(kit);
        var p=body(c,s,type);
        var ship=s.contact(c,kit.flight().id());
        double v=ship.velocity().distance(p.velocity());
        double gap=ship.center().distance(p.center())-p.radius()-ship.radius();
        peak=Math.max(peak,v);
        minimum=Math.min(minimum,gap);
        check(gap>=-.25, "Powered rendezvous entered "+type+" envelope at "+v+" gap="+gap);
        if(gap<=100 && Double.isNaN(speedAt100)) speedAt100=v;
        if(gap<=10 && Double.isNaN(speedAt10)) speedAt10=v;
        if(state.equals("approach") && gap<6 && v<1) settled++; else settled=0;
        if(settled>=10) {
            check(peak>=510 && speedAt100<62 && speedAt10<20,"No approach braking: "+peak+"/"+speedAt100+"/"+speedAt10);
            log("DEEP_APPROACH body=%s peak=%.5f at100=%.5f at10=%.5f minGap=%.5f finalGap=%.5f finalRelSpeed=%.6f propJ=%.4f",
                    type.id(),peak,speedAt100,speedAt10,minimum,gap,v,kit.flight().power.propulsionConsumed);
            done=true;
        }
        if(tick%1000==0) log("DEEP_APPROACH_PROGRESS tick=%d gap=%.4f speed=%.4f mode=%s",tick,gap,v,kit.flight().mode());
        return done;
    }
}
