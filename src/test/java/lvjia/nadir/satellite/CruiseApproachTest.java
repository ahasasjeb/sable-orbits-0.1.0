package lvjia.nadir.satellite;

import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CruiseApproachTest {
    @Test void movingClearAndLongNearMissAreNotThreats() {
        var d=new Vector3d(-1000000,0,0);
        assertTrue(CruiseApproach.incoming(d,new Vector3d(2048,0,0),5));
        assertFalse(CruiseApproach.incoming(d,new Vector3d(-2048,0,0),5));
        assertFalse(CruiseApproach.incoming(d.set(-1000000,5.01,0),new Vector3d(2048,0,0),5));
    }
    @Test void respectsMassLimitedBrakeDistanceAndSensorDelay() {
        assertEquals(12,CruiseApproach.speedLimit(4,8));
        double at20k=CruiseApproach.speedLimit(20000,8);
        assertTrue(at20k<600 && at20k>500);
        assertTrue(CruiseApproach.speedLimit(20000,1)<at20k);
        var speed=2048.0; var gap=300000.0;
        double min=Double.POSITIVE_INFINITY;
        for(int i=0;i<100000 && gap>24;i++){
            if(i%8==0)min=CruiseApproach.speedLimit(gap,8);
            double accel=Math.clamp(2*(min-speed),-16,16);
            speed+=accel*.025; gap-=speed*.025;
        }
        assertTrue(speed<18,"arrived too fast: "+speed);
    }
}
