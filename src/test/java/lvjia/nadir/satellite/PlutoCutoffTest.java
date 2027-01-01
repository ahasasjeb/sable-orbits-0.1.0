package lvjia.nadir.satellite;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlutoCutoffTest {
    @Test void emptyBatteryCannotInterlockExplicitFreefall() {
        var f=new Satellite();
        f.plutoBerth=new PlutoBerth(null,null,11); // inert lease; cutoff must not query either body
        f.power.restore(0);
        assertTrue(f.enterFreefall());
        assertNull(f.plutoBerth);
        assertEquals("freefall",f.mode());
        assertEquals(0,f.power.charge);
        assertEquals(0,f.power.propulsionConsumed);
        assertTrue(f.enterFreefall());
    }

    @Test void laterClearanceCheckCannotRearmOrRewriteAPilotsOrbit() {
        var f=new Satellite();
        var pluto=java.util.UUID.randomUUID();
        f.configure(pluto,70,.73); f.plutoParking=true; f.eccentricity=.001; f.inclination=.2;
        assertEquals("unchanged",PlutoBerth.widenIfCurrent(f,pluto,55));
        assertEquals("expanded",PlutoBerth.widenIfCurrent(f,pluto,81));
        assertEquals(.73,f.phase); assertEquals(.2,f.inclination);
        double axis=f.radius;
        f.enterFreefall();
        assertEquals("released",PlutoBerth.widenIfCurrent(f,pluto,130));
        assertEquals("freefall",f.mode()); assertEquals(axis,f.radius);
        f.configure(pluto,62,1);
        assertEquals("released",PlutoBerth.widenIfCurrent(f,pluto,130));
        assertEquals(62,f.radius);
    }

    @Test void olderEarthMissionKeepsItsExistingInterlock() {
        var t=new CompoundTag();
        t.putString("face","UP"); t.putString("phase","TRANSFER");
        var f=new Satellite();
        f.startLanding(LandingMission.load(t));
        assertFalse(f.enterFreefall());
        assertTrue(f.onMission());
        assertEquals("transfer",f.mode());
    }
}
