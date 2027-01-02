package lvjia.nadir.satellite;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlutoSurveyTest {
    @Test void actualTravelIsNecessaryAndNadirAndTimeBothGateSnapshots() {
        var r=new Vector3d(0,-72,0);
        var s=new PlutoSurvey(r);
        var v=new Vector3d(); var out=new Vector3d();
        for(int i=0;i<5000;i++) s.velocity(r,v,72,out);
        assertEquals(1,s.pass()); assertEquals(0,s.degrees(),1e-9);
        assertFalse(s.due(16000,new Vector3d(0,-1,0),1));
        v.set(4.2,0,0); s.velocity(r,v,72,out);
        var here=new Vector3d(0,-1,0); assertTrue(s.due(16000,here,1));
        s.exposed(16000,here);
        var other=new Vector3d(1,0,0);
        assertFalse(s.due(16079,other,1));
        assertFalse(s.due(16081,here,1));
        assertFalse(s.due(16081,other,.95));
        assertTrue(s.due(16081,other,1));
    }

    @Test void exteriorTracksAreContinuousOrthogonalAndActuallyComplete() {
        // Drive the velocity field through an ordinary lagged integrator. This
        // is a deterministic unit check, distinct from the full native flight.
        var r=new Vector3d(5,-52,7); var v=new Vector3d(); var out=new Vector3d();
        var s=new PlutoSurvey(r); double minRadius=1e9, maxFirstX=0, maxFirstZ=0, maxSecondZ=0;
        for(int i=0;i<42000 && !s.done();i++) {
            s.velocity(r,v,72,out); v.lerp(out,.035); r.fma(.01,v);
            if (s.pass()!=0) minRadius=Math.min(minRadius,r.length());
            if (s.pass()==1) { maxFirstX=Math.max(maxFirstX,Math.abs(r.x)); maxFirstZ=Math.max(maxFirstZ,Math.abs(r.z)); }
            if (s.pass()==2) maxSecondZ=Math.max(maxSecondZ,Math.abs(r.z));
        }
        assertTrue(s.done()); assertEquals(360,s.degrees(),1e-6);
        assertTrue(minRadius>70); assertTrue(maxFirstX>70); assertTrue(maxFirstZ<2); assertTrue(maxSecondZ>70);
    }
}
