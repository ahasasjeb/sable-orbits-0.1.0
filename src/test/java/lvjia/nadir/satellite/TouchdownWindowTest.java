package lvjia.nadir.satellite;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TouchdownWindowTest {
    @Test void independentTightStationarySamplesNotSolverSubstepsTripTheSwitch() {
        var s=new TouchdownWindow(); var p=new Vector3d();
        for(int i=0;i<100;i++) assertFalse(s.sample(20,.001,.04,p));
        for(int t=21;t<55;t++) assertFalse(s.sample(t,t%4==0?.001:.032,.04,p.set(.015*Math.sin(t),.01,0)));
        assertTrue(s.sample(55,.003,.04,p));
        // 100 further supported ticks are observed by the state machine.
        for(int t=56;t<=155;t++) assertTrue(s.sample(t,t%5==0?-.004:.045,.04,p));
        assertFalse(s.sample(156,-.1,.04,p)); // loss of supporting geometry must de-arm the window
    }
    @Test void hoveringGlidingOrCrossingThePlaneCannotClaimLanding() {
        var p=new Vector3d(); var s=new TouchdownWindow();
        for (int t=0;t<130;t++) assertFalse(s.sample(t,.035,0,p)); // no tight contact
        s.reset();
        for (int t=0;t<100;t++) {
            double gap=.14-.01*t;
            assertFalse(s.sample(t,gap,0,p.set(0,gap,0)));
        }
        s.reset();
        for (int t=0;t<100;t++) assertFalse(s.sample(t,.004,.2,p.set(t*.012,0,0)));
        s.reset();
        for (int t=0;t<100;t++) assertFalse(s.sample(3L*t,.002,.1,p));
    }
}
