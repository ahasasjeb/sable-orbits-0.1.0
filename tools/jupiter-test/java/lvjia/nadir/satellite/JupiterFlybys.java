package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.PlanetaryWorld;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Four physical Workshop satellites in the shipping planetary preset. A one-time initial condition
 * puts each on the inbound arc; only the production server/physics and its Lua command run after launch.
 * Compare on both crossings of one Jupiter-centered sphere, not at periapsis.
 */
@EventBusSubscriber(modid = Nadir.ID)
public final class JupiterFlybys {
    private static final double LAUNCH = 700, GATE = 600, V_INFINITY = 4;
    private static final Celestial[] MOONS = { Celestial.IO, Celestial.EUROPA, Celestial.GANYMEDE, Celestial.CALLISTO };
    private static final boolean LEGACY = Boolean.getBoolean("nadir.testLegacyCoast");
    private static final List<Pass> passes = new ArrayList<>();

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick < 10) return;
        var level = server.overworld();
        var container = SubLevelContainer.getContainer(level);
        var solar = Nadir.system(level, container);
        if (passes.isEmpty()) {
            check(PlanetaryWorld.isSurface(level) && Nadir.COMPUTERS, "Needs real planetary world and CC:Tweaked");
            solar.generate(container);
            for (int signedPeriapsis : new int[]{-135, -235, -350, 235}) {
                passes.add(launch(container, solar, signedPeriapsis));
            }
            if (!LEGACY) CruiseComparison.start(container, solar);
            server.tickRateManager().requestGameToSprint(9000);
        }
        boolean done = true;
        for (var pass : passes) {
            if (!pass.exited) pass.sample(container, solar, tick);
            done &= pass.exited && "verified".equals(pass.computer.getLabel());
            if (pass.exited && !"ballistic".equals(pass.computer.getLabel()))
                check("verified".equals(pass.computer.getLabel()), "Lua energy audit: " + pass.computer.getLabel());
        }
        if (!LEGACY) done &= CruiseComparison.tick(container, solar, tick);
        if (!done) {
            check(tick < 8800, "Flyby timed out: " + passes.stream().map(p -> p.aim + ":" + p.min).toList());
            return;
        }
        for (int i = 1; i < 3; i++) {
            var nearer = passes.get(i - 1);
            var farther = passes.get(i);
            check(nearer.turn > farther.turn && nearer.gain > farther.gain, "Distance ordering");
        }
        check(Math.abs(passes.get(1).turn - passes.get(3).turn) < 3, "Mirror turn mismatch");
        server.saveEverything(false, true, true);
        LogUtils.getLogger().info("JUPITER_FLYBYS_COMPLETE ticks={}", tick);
        server.halt(false);
    }

    private static Pass launch(ServerSubLevelContainer c, SolarSystem system, int aim) {
        var jupiter = system.contact(c, system.find(c, Celestial.JUPITER).getUniqueId());
        var sun = system.contact(c, system.sun(c).getUniqueId());
        double mu = OrbitMath.SOLAR_G * jupiter.mass();
        double speed = Math.sqrt(V_INFINITY * V_INFINITY + 2 * mu / LAUNCH);
        double b = aim * Math.sqrt(V_INFINITY * V_INFINITY + 2 * mu / Math.abs(aim)) / speed;
        var tangent = new Vector3d(jupiter.velocity()).sub(sun.velocity());
        tangent.y = 0;
        tangent.normalize();
        var incoming = new Vector3d(-tangent.z, 0, tangent.x);
        var origin = new Vector3d(jupiter.center()).fma(-Math.sqrt(LAUNCH * LAUNCH - b * b), incoming).fma(b, tangent);
        var kit = ProbeKit.launch(c, system, origin, new Vector3d(jupiter.velocity()).fma(speed, incoming), program());
        return new Pass(aim, kit.flight(), kit.computer());
    }

    private static String program() {
        return """
                local ok, err = pcall(function()
                    assert(orbit.isOnboard() and orbit.power().manufactured)
                    assert(orbit.inspect('jupiter').distance > 600)
                    %s
                    assert(orbit.telemetry().mode == '%s')
                    local propulsion = orbit.power().propulsionConsumed
                    os.setComputerLabel('ballistic')
                    -- Keep the onboard computer alive; no more steering or propulsion commands.
                    os.pullEvent('jupiter_flyby_done')
                    %s
                    os.setComputerLabel('verified')
                end)
                if not ok then os.setComputerLabel(tostring(err):sub(-30)) end
                """.formatted(LEGACY ? "orbit.setAvoidance(false); orbit.attitude('free'); orbit.fly('coast')"
                        : "orbit.setAvoidance(true); orbit.attitude('damp'); orbit.fly('freefall')",
                LEGACY ? "coast" : "freefall",
                LEGACY ? "" : "assert(type(propulsion) == 'number' and orbit.power().propulsionConsumed == propulsion, 'powered flyby')");
    }

    private record Frame(double tick, Vector3d jPos, Vector3d jVel, Vector3d sunVel, double sunEnergy,
                         double consumed, double charge) {
        double range() { return jPos.length(); }

        Frame atGate(Frame next) {
            double t = (GATE - range()) / (next.range() - range());
            check(t >= 0 && t <= 1, "Unbracketed crossing");
            return new Frame(mix(tick, next.tick, t), jPos.lerp(next.jPos, t, new Vector3d()),
                    jVel.lerp(next.jVel, t, new Vector3d()), sunVel.lerp(next.sunVel, t, new Vector3d()),
                    mix(sunEnergy, next.sunEnergy, t), mix(consumed, next.consumed, t), mix(charge, next.charge, t));
        }

        private static double mix(double a, double b, double t) { return a + t * (b - a); }
    }

    private static final class Pass {
        final int aim;
        final Satellite flight;
        final ServerComputer computer;
        Frame last, entry;
        boolean exited;
        double min = Double.POSITIVE_INFINITY, moonClearance = Double.POSITIVE_INFINITY, turn, gain;

        Pass(int aim, Satellite flight, ServerComputer computer) {
            this.aim = aim;
            this.flight = flight;
            this.computer = computer;
        }

        void sample(ServerSubLevelContainer c, SolarSystem system, int tick) {
            var ship = system.contact(c, flight.id());
            var jupiter = system.contact(c, system.find(c, Celestial.JUPITER).getUniqueId());
            var sun = system.contact(c, system.sun(c).getUniqueId());
            var sVel = ship.velocity().sub(sun.velocity(), new Vector3d());
            var sEnergy = 0.5 * sVel.lengthSquared() - OrbitMath.SOLAR_G * sun.mass() / ship.center().distance(sun.center());
            var now = new Frame(tick, ship.center().sub(jupiter.center(), new Vector3d()),
                    ship.velocity().sub(jupiter.velocity(), new Vector3d()), sVel, sEnergy, flight.power.consumed, flight.power.charge);
            min = Math.min(min, now.range());
            for (var moon : MOONS) {
                var body = system.contact(c, system.find(c, moon).getUniqueId());
                moonClearance = Math.min(moonClearance, ship.center().distance(body.center()) - body.radius() - ship.radius());
            }
            check(moonClearance > 2, "Moon encounter contaminated flyby: " + moonClearance);
            check(min > jupiter.radius() + ship.radius() + 2, "Entered the giant or its atmosphere: " + min);
            if (last != null && last.range() > GATE && now.range() <= GATE) {
                entry = last.atGate(now);
                LogUtils.getLogger().info("JUPITER_INGRESS aim={} tick={} label={}", aim, tick, computer.getLabel());
            }
            if (entry != null) {
                check("ballistic".equals(computer.getLabel()) && (LEGACY ? "coast" : "freefall").equals(flight.mode()), "Lost Lua ballistic mode: " + computer.getLabel());
                check(flight.jets() == 0 && flight.lastForce.lengthSquared() == 0, "Thrust during coast");
                check(c.collectForceLoadedSubLevels().contains(c.getSubLevel(flight.id())), "Satellite stopped loading");
                if (now.range() >= GATE && last.range() < GATE) {
                    exit(last.atGate(now), OrbitMath.SOLAR_G * jupiter.mass());
                }
            }
            last = now;
        }

        private void exit(Frame out, double mu) {
            check(entry.jPos.dot(entry.jVel) < 0 && out.jPos.dot(out.jVel) > 0, "Not a flyby");
            double seconds = (out.tick - entry.tick) / 20;
            double used = out.consumed - entry.consumed;
            turn = Math.toDegrees(entry.jVel.angle(out.jVel));
            gain = out.sunEnergy - entry.sunEnergy;
            double h = entry.jPos.cross(entry.jVel, new Vector3d()).length();
            double e = Math.sqrt(1 + (entry.jVel.lengthSquared() - 2 * mu / GATE) * h * h / (mu * mu));
            double cosTrue = (h * h / (mu * GATE) - 1) / e;
            double predicted = Math.toDegrees(2 * Math.atan2(Math.sqrt(1 - cosTrue * cosTrue), e + cosTrue));
            check(Math.abs(turn - predicted) < 3, "Bend not explained by Jupiter gravity: " + turn + " vs " + predicted);
            check(Math.abs(min - Math.abs(aim)) < 6, "Wrong periapsis: " + min);
            check(Math.abs(entry.jVel.length() - out.jVel.length()) < .025, "Planet-relative speed changed");
            check(aim < 0 ? gain > .15 : gain < -.15, "Wrong heliocentric energy sign: " + gain);
            check(Math.abs(used - 1.5 * seconds) < .7, "Unexpected energy beyond avionics: " + used + " J over " + seconds + " s");
            LogUtils.getLogger().info(String.format(Locale.ROOT,
                    "JUPITER_PASS id=%s aim=%d rp=%.3f turn=%.3f expected=%.3f helioIn=%.5f helioOut=%.5f dEnergy=%+.5f jIn=%.5f jOut=%.5f seconds=%.2f used=%.3f netBattery=%+.3f nearestMoonClearance=%.2f "
                            + "helioVecIn=(%.5f,%.5f,%.5f) helioVecOut=(%.5f,%.5f,%.5f)",
                    flight.id(), aim, min, turn, predicted, entry.sunVel.length(), out.sunVel.length(), gain,
                    entry.jVel.length(), out.jVel.length(), seconds, used, out.charge - entry.charge, moonClearance,
                    entry.sunVel.x, entry.sunVel.y, entry.sunVel.z, out.sunVel.x, out.sunVel.y, out.sunVel.z));
            exited = true;
            computer.queueEvent("jupiter_flyby_done", null);
        }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException("Jupiter flyby: " + reason);
    }
}
