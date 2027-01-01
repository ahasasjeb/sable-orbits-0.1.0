package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** Each kit starts at rest. A real Lua pilot accelerates, coasts for ≥3 s, then brakes to rest. */
final class OpenSpaceTrial implements DeepCruiseServer.Trial {
    private final ProbeKit kit;
    private final int requested;
    private final Vector3d initial;
    private Vector3d previous;
    private int start, coast, coastEnd, holdStart;
    private double holdStartJ,holdDrive;
    private double peak, maxStep, lastSpeed, coastJ, boostJ, mass;
    private boolean done;

    static OpenSpaceTrial launch(ServerSubLevelContainer c, SolarSystem s, int speed, int lane) {
        // Separate lanes in deep space; no planet encounter required to build up speed.
        var origin = new Vector3d(2_000_000, 192, -700_000 + 2500*lane);
        String script="""
                orbit.attitude('free')
                orbit.fly('velocity', %d, %d, 0)
                os.setComputerLabel('accelerating')
                os.pullEvent('rated_speed')
                orbit.fly('freefall')
                os.setComputerLabel('coasting')
                os.pullEvent('verified_coast')
                orbit.fly('velocity', 0, 0, 0)
                os.setComputerLabel('braking')
                os.pullEvent('verified_stop')
                """.formatted(speed==48 ? speed : 0, speed==48 ? 0 : speed);
        return new OpenSpaceTrial(ProbeKit.launch(c,s,origin,new Vector3d(),startup(script)),speed,origin);
    }
    private OpenSpaceTrial(ProbeKit kit,int requested,Vector3d initial) {
        this.kit=kit; this.requested=requested; this.initial=initial;
    }

    @Override public boolean sample(ServerSubLevelContainer c, SolarSystem s, int tick) {
        if (done) return true;
        var f=kit.flight();
        var ship=s.contact(c,f.id());
        check(ship!=null && c.collectForceLoadedSubLevels().contains(c.getSubLevel(f.id())), "Lost kit or load ticket");
        var state=label(kit);
        double v=ship.velocity().length();
        mass=ship.mass();
        if (start==0 && state.equals("accelerating")) start=tick;
        if (previous!=null) {
            double step=previous.distance(ship.center());
            // One physical tick, not a discontinuous jump, with a conservative bound for native float rounding.
            check(step<=Math.max(lastSpeed,v)*.05 + 1, "Position jump at "+requested+": "+step);
            maxStep=Math.max(maxStep,step);
        }
        previous=new Vector3d(ship.center()); lastSpeed=v; peak=Math.max(peak,v);
        if (state.equals("accelerating") && v >= requested-.025) {
            if(holdStart==0){holdStart=tick;holdStartJ=f.power.propulsionConsumed;}
            // Hold the highest speed under active control, not just engine-off freefall.
            if(requested<2048 || tick-holdStart>=60) {
                holdDrive=f.power.propulsionConsumed-holdStartJ;
                check(holdDrive<.3,"Unexpected high-speed maintenance charge: "+holdDrive);
                kit.computer().queueEvent("rated_speed",null);
            }
        }
        if (state.equals("coasting") && f.mode().equals("freefall")) {
            if (coast==0) {
                coast=tick; coastJ=f.power.propulsionConsumed; boostJ=coastJ;
                check(Math.abs(coastJ-.6*mass*requested)<Math.max(1,.003*requested),
                        "Wrong acceleration charge: "+coastJ);
            }
            check(coastJ==f.power.propulsionConsumed && f.jets()==0, "Freefall fired thrust");
            if (tick-coast>=60) {
                coastEnd=tick;
                kit.computer().queueEvent("verified_coast",null);
            }
        }
        if (state.equals("braking") && v<.025) {
            check(coastEnd-coast>=60, "Missing freefall sample");
            double gross=f.power.propulsionConsumed;
            check(Math.abs(gross-2*.6*mass*requested)<Math.max(2,.006*requested),
                    "Wrong total drive charge: "+gross);
            check(Math.abs(peak-requested)<.1, "Did not reach commanded speed");
            check(ship.center().distance(initial)>requested*3, "No actual journey");
            log("DEEP_OPEN speed=%d axis=%s peak=%.6f mass=%.5f elapsed=%.2fs coast=%.2fs activeHoldJ=%.6f boostJ=%.6f brakeJ=%.6f freefallJ=0 totalDriveJ=%.6f displacement=%.4f maxTickStep=%.6f",
                    requested,requested==48?"x":"y",peak,mass,(tick-start)/20.,(coastEnd-coast)/20.,holdDrive,boostJ,gross-boostJ,gross,ship.center().distance(initial),maxStep);
            done=true;
        }
        return done;
    }
}
