package lvjia.nadir.universe;

import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SweptBoxesTest {
    final Vector3d n=new Vector3d();
    final SweptBoxes sweep=new SweptBoxes();
    void axis(double x,double y,double z,Vector3d path) {
        sweep.frame(new Vector3d(x,0,0),new Vector3d(0,y,0),new Vector3d(0,0,z),path);
    }

    @Test void spansBothEndpointsAndThinSolidInOneStep() {
        axis(.5,.5,.5,new Vector3d(50,0,0));
        assertEquals((20-.5-.0625)/50,sweep.hit(-20,.4,0,.0625,.5,.5,1,n),1e-12);
        assertEquals(0, n.distance(-1,0,0), 1e-12);
        assertTrue(Double.isInfinite(sweep.hit(-20,1.01,0,.0625,.5,.5,1,n)));
    }

    @Test void movingRelativeAndStartingOverlapCanExit() {
        axis(.5,.5,.5,new Vector3d(-10,0,0));
        assertEquals(.3, sweep.hit(4,0,0,.5,.5,.5,1,n), 1e-12);
        assertEquals(0,sweep.hit(.95,0,0,.5,.5,.5,1,n));
        assertTrue(Double.isInfinite(sweep.hit(-.95,0,0,.5,.5,.5,1,n)));
    }

    @Test void tiltedWingCornerOnlyAndRotatedNarrowMiss() {
        var q=new Quaterniond().rotateZ(Math.PI/4);
        sweep.frame(q.transform(new Vector3d(4,0,0)),q.transform(new Vector3d(0,.1,0)),
                new Vector3d(0,0,.1),new Vector3d(0,0,10));
        // A tip hits but the centre ray misses. Mirroring Y puts the target in the
        // rotated box's empty AABB corner (would falsely collide on just 3 axes).
        assertEquals(.44,sweep.hit(-2.5,-2.5,-5,.25,.25,.5,1,n),1e-12);
        assertTrue(Double.isInfinite(sweep.hit(-2.5,2.5,-5,.25,.25,.5,1,n)));
    }

    @Test void secondWallLimitsTheFirstWallsResidualTangentialTravel() {
        var path=new Vector3d(30,30,4); var nx=new Vector3d(); var ny=new Vector3d(); var impulse=new Vector3d();
        for(int i=0;i<8;i++){
            axis(.5,.5,.5,path);
            double tx=sweep.hit(-5.5,0,0,.5,100,100,1,nx);
            double ty=sweep.hit(0,-7.5,0,100,.5,100,1,ny);
            double t=Math.min(tx,ty);
            if(t>=1-1e-8) break;
            SatelliteContactGuard.project(tx<=ty?nx:ny,path,t,1,Double.POSITIVE_INFINITY,impulse);
            path.add(impulse);
        }
        assertEquals(4.5,path.x,1e-9);
        assertEquals(6.5,path.y,1e-9);
        assertEquals(4,path.z,1e-9);
    }

    @Test void acuteWedgeDoesNotLeakAfterNormalIterationBudget() {
        var path=new Vector3d(40,.1,0);
        var n1=new Vector3d(); var n2=new Vector3d(); var kick=new Vector3d();
        boolean usedFallback=false;
        for (int i=0;i<=8;i++) {
            double a=wedgeHit(10,path,n1), b=wedgeHit(170,path,n2), t=Math.min(a,b);
            if (t>=1-1e-8) break;
            if (i==8) { SatelliteContactGuard.stick(path,t,1,Double.POSITIVE_INFINITY,kick); usedFallback=true; }
            else SatelliteContactGuard.project(a<=b?n1:n2,path,t,1,Double.POSITIVE_INFINITY,kick);
            path.add(kick);
        }
        assertTrue(usedFallback);
        assertTrue(wedgeHit(10,path,n1)>=1-1e-8 && wedgeHit(170,path,n2)>=1-1e-8);
        assertTrue(path.x<10);
    }

    private double wedgeHit(double angle, Vector3d path, Vector3d normal) {
        var q=new Quaterniond().rotateZ(Math.toRadians(angle));
        var from=q.transformInverse(new Vector3d(-10,0,0)).add(0,.05,0);
        sweep.frame(q.transformInverse(new Vector3d(.25,0,0)),q.transformInverse(new Vector3d(0,.25,0)),
                new Vector3d(0,0,.25),q.transformInverse(new Vector3d(path)));
        double t=sweep.hit(from.x,from.y,from.z,100,.05,10,1,normal);
        if (t<1) q.transform(normal);
        return t;
    }

    @Test void movingLightContactConservesPairMomentumAndKeepsTangentialVelocity() {
        var craft=new Vector3d(256,4,0); var obstacle=new Vector3d(30,2,-1);
        var p=craft.mul(4,new Vector3d()).fma(.2,obstacle);
        var impulse=new Vector3d();
        SatelliteContactGuard.project(new Vector3d(-1,0,0),craft.sub(obstacle,new Vector3d()),.25,4,.2,impulse);
        craft.fma(1/4.0,impulse); obstacle.fma(-1/.2,impulse);
        assertEquals(0,p.distance(craft.mul(4,new Vector3d()).fma(.2,obstacle)),1e-9);
        assertEquals((256-30)*.25,craft.x-obstacle.x,1e-9);
        assertEquals(4,craft.y); assertEquals(-1,obstacle.z);
    }

    @Test void obliqueImpactDriftsToContactThenCompletesOnlyRemainingInwardNormalImpulse() {
        var normal = new Vector3d(-.938,0,-.346).normalize();
        var a = new Vector3d(2048,4,0); var b = new Vector3d(.25,1,-2);
        var v0 = a.sub(b,new Vector3d()); var p0 = new Vector3d(a).mul(13).fma(165,b);
        var J = new Vector3d(); double t=.48;
        SatelliteContactGuard.project(normal,v0,t,13,165,J);
        a.fma(1/13.,J); b.fma(-1/165.,J);
        var drift = a.sub(b,new Vector3d()); assertEquals(t*normal.dot(v0), normal.dot(drift), 1e-10);
        assertTrue(SatelliteContactGuard.complete(normal,drift,13,165,false,J));
        a.fma(1/13.,J); b.fma(-1/165.,J);
        var after = a.sub(b,new Vector3d());
        assertEquals(0,normal.dot(after),1e-10); // real separating velocity, not TOI-weighted
        assertEquals(0,after.distance(v0.fma(-normal.dot(v0),normal)),1e-10); // preserves tangent
        assertEquals(0,p0.distance(a.mul(13,new Vector3d()).fma(165,b)),1e-8);
        assertFalse(SatelliteContactGuard.complete(normal,normal.mul(50,new Vector3d()),13,165,false,J)); // native rebound
    }

    @Test void broadPhaseUsesThisStepRelativeVelocityEvenAfterEqualOppositeKicks() {
        var d=new Vector3d(-80,0,0);
        assertFalse(SatelliteContactGuard.mayHit(d,new Vector3d(2048,0,0),.025,6));
        // Body was stationary at the last radar sweep but just got a 2048 block/s recoil.
        assertTrue(SatelliteContactGuard.mayHit(d,new Vector3d(4096,0,0),.025,6));
        assertFalse(SatelliteContactGuard.mayHit(d.set(-80,7,0),new Vector3d(4096,0,0),.025,6));
    }

    @Test void foldedYBeltObserverUsesTrueWorldCoordinatesAndSweptRelativeMotion() {
        var observer=new BeltObserver(new Vector3d(2_000_000,700,4e6),new Vector3d(0,2000,0));
        assertTrue(observer.near(new Vector3d(2e6,1100,4e6),new Vector3d(0,10,0),48*48));
        assertFalse(observer.near(new Vector3d(2e6+60,1100,4e6),new Vector3d(),48*48));
        assertFalse(observer.near(new Vector3d(2e6,188,4e6),new Vector3d(),48*48));
        var stationary=new BeltObserver(new Vector3d(),null);
        assertTrue(stationary.near(new Vector3d(450,0,0),new Vector3d(-2048,0,0),48*48));
    }
}
