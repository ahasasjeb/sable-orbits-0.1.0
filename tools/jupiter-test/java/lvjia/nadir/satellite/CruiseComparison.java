package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import java.util.Locale;

/** Paired civilian satellite cruise, on the real CC and Sable server. Not part of the production mod. */
final class CruiseComparison {
    private static Trip economy, explicit;
    private static boolean done;

    static void start(ServerSubLevelContainer container, SolarSystem system) {
        economy = launch(container, system, false);
        explicit = launch(container, system, true);
    }

    private static Trip launch(ServerSubLevelContainer container, SolarSystem system, boolean explicitSpeed) {
        // Far from the Sun/giants and separated by 1000 blocks: weak, nearly equal real gravity.
        var origin = new Vector3d(2_000_000, 192, explicitSpeed ? 1_500 : 500);
        var kit = ProbeKit.launch(container, system, origin, new Vector3d(), program(explicitSpeed));
        return new Trip(explicitSpeed, kit.computer(), kit.flight());
    }

    private static String program(boolean explicitSpeed) {
        return """
                local function mag(x,y,z) return math.sqrt(x*x+y*y+z*z) end
                local ok, err = pcall(function()
                    assert(orbit.isOnboard() and orbit.power().manufactured)
                    orbit.setAvoidance(false)
                    orbit.attitude('free')
                    orbit.fly('freefall')
                    local b = orbit.telemetry()
                    local p = b.position
                    assert(mag(b.velocity.x,b.velocity.y,b.velocity.z) < 0.01)
                    -- Use the same complete leg for both identical kits. If mass is small,
                    -- shorten it just enough for an economy/explicit speed difference.
                    local dist = math.min(300, 20*b.mass)
                    local x, y, z = p.x, p.y, p.z+dist
                    local start = orbit.power()
                    orbit.fly('waypoint', x, y, z%s)
                    local cruise = orbit.plan().cruiseSpeed
                    assert(cruise and %s, 'bad cruise')
                    os.setComputerLabel('cruise')
                    local settled = 0
                    for i=1,1800 do
                        sleep(0.2)
                        local s = orbit.telemetry()
                        local q,v = s.position,s.velocity
                        assert(s.mode == 'waypoint')
                        if mag(q.x-x,q.y-y,q.z-z)<0.04 and mag(v.x,v.y,v.z)<0.05 then
                            settled = settled+1
                            if settled>=5 then
                                local e = orbit.power()
                                assert(e.propulsionConsumed >= start.propulsionConsumed)
                                local used = e.consumed-start.consumed
                                local prop = e.propulsionConsumed-start.propulsionConsumed
                                orbit.fly('freefall')
                                os.setComputerLabel(string.format('D %%.2f %%.2f %%.2f %%.2f',used,prop,cruise,(s.tick-b.tick)/20))
                                os.pullEvent('cruise_comparison_done')
                                return
                            end
                        else settled=0 end
                    end
                    error('waypoint timeout')
                end)
                if not ok then os.setComputerLabel('E '..tostring(err):sub(-28)) end
                """.formatted(explicitSpeed ? ", 12" : "", explicitSpeed ? "cruise == 12" : "cruise >= 3 and cruise < 12");
    }

    static boolean tick(ServerSubLevelContainer container, SolarSystem system, int tick) {
        if (done) return true;
        if (economy == null || explicit == null) throw new IllegalStateException("Cruise fixture was not started");
        economy.sample(container, system);
        explicit.sample(container, system);
        if (economy.energy == null || explicit.energy == null) {
            check(tick < 8000, "Cruise timeout " + economy.pc.getLabel() + " / " + explicit.pc.getLabel());
            return false;
        }
        check(Math.abs(economy.mass-explicit.mass) < 1e-6, "Mismatched kit mass");
        check(economy.energy[0] < explicit.energy[0], "Gross electrical energy didn't decrease");
        check(economy.energy[1] < explicit.energy[1], "Propulsion expenditure didn't decrease");
        check(economy.energy[2] < explicit.energy[2] && economy.energy[3] > explicit.energy[3], "Inconsistent cruise comparison");
        LogUtils.getLogger().info("CRUISE_COMPARISON_COMPLETE");
        done = true;
        return true;
    }

    private static final class Trip {
        final boolean explicit;
        final ServerComputer pc;
        final Satellite flight;
        double[] energy;
        double mass;
        double peak;

        Trip(boolean explicit, ServerComputer pc, Satellite flight) {
            this.explicit = explicit;
            this.pc = pc;
            this.flight = flight;
        }

        void sample(ServerSubLevelContainer container, SolarSystem system) {
            if (energy != null) return;
            var label = pc.getLabel();
            if (label == null) return;
            check(!label.startsWith("E "), label);
            var contact = system.contact(container, flight.id());
            mass = contact.mass();
            if (label.equals("cruise")) {
                peak = Math.max(peak, contact.velocity().length());
                check(container.collectForceLoadedSubLevels().contains(container.getSubLevel(flight.id())), "Lost load ticket");
                return;
            }
            if (!label.startsWith("D ")) return;
            var fields = label.split(" ");
            check(fields.length == 5, "Corrupt result " + label);
            energy = new double[4];
            for (int i=0; i<4; i++) energy[i] = Double.parseDouble(fields[i+1]);
            check(contact.velocity().length() < .055, "Did not actually stop at waypoint");
            check(peak > energy[2] * .95 && peak < energy[2] * 1.05, "Cruise speed not observed");
            LogUtils.getLogger().info(String.format(Locale.ROOT,
                    "CRUISE_RESULT mode=%s mass=%.4f distance=%.3f speed=%.2f measuredPeak=%.4f seconds=%.2f grossJ=%.2f propulsionJ=%.2f",
                    explicit ? "explicit" : "economy", mass, Math.min(300, 20*mass), energy[2], peak, energy[3], energy[0], energy[1]));
        }
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException("Cruise comparison: " + why);
    }
}
