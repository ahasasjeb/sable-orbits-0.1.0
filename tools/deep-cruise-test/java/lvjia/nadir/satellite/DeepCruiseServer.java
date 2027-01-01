package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.PlanetaryWorld;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A real seeded planetary world, native Sable bodies and real computers. No flight edits after deployment. */
@EventBusSubscriber(modid=Nadir.ID)
public final class DeepCruiseServer {
    static final boolean BASELINE = Boolean.getBoolean("nadir.deep.baseline");
    private static final List<Trial> trials = new ArrayList<>();

    @FunctionalInterface
    interface Trial {
        boolean sample(ServerSubLevelContainer container, SolarSystem solar, int tick);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick < 10) return;
        var level = server.overworld();
        var c = SubLevelContainer.getContainer(level);
        var solar = Nadir.system(level, c);
        if (Boolean.getBoolean("nadir.deep.pluto")) { PlutoTransfer.tick(server,c,solar); return; }
        if (trials.isEmpty()) {
            check(PlanetaryWorld.isSurface(level) && Nadir.COMPUTERS, "Requires a real planetary world and CC");
            boolean ignoreChunks=dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.of(level).ignoreChunks();
            check(ignoreChunks==Boolean.getBoolean("nadir.deep.pristineVacuum"),"Unexpected terrain setting");
            log("DEEP_SUITE_TERRAIN ignoreChunks=%b",ignoreChunks);
            solar.generate(c);
            if (!Boolean.getBoolean("nadir.deep.contactsOnly")) {
                trials.add(OpenSpaceTrial.launch(c, solar, 48, 0));
                if (!BASELINE) {
                    trials.add(OpenSpaceTrial.launch(c, solar, 512, 1));
                    trials.add(OpenSpaceTrial.launch(c, solar, 2048, 2));
                    trials.add(ApproachTrial.launch(c, solar, Celestial.JUPITER));
                    trials.add(TransitGuardTrial.launch(c, solar, false));
                    trials.add(TransitGuardTrial.launch(c, solar, true));
                }
            }
            if (!BASELINE) trials.add(PlaneTrial.launch(c,solar));
            trials.add(PassiveContactTrial.launch(c, solar, false));
            trials.add(PassiveContactTrial.launch(c, solar, true));
            server.tickRateManager().requestGameToSprint(10000);
        }
        boolean done = true;
        for (var trial : trials) done &= trial.sample(c, solar, tick);
        check(tick < 9900, "Cruise test timed out");
        if (done) {
            log("DEEP_CRUISE_VERIFIED ticks=%d baseline=%b", tick, BASELINE);
            server.halt(false);
        }
    }

    static String startup(String body) {
        return """
            local ok, err=pcall(function()
              assert(orbit.isOnboard() and orbit.power().manufactured, 'missing satellite computer')
              %s
            end)
            if not ok then os.setComputerLabel('ERROR '..tostring(err):sub(-24)) end
            """.formatted(body);
    }

    static SolarSystem.Contact body(ServerSubLevelContainer c, SolarSystem s, Celestial type) {
        return s.contact(c, s.find(c, type).getUniqueId());
    }

    // Remove only this disposable kit after its final measurement, so completed high-speed
    // traces no longer stream unrelated void chunks during the other trials.
    static void retire(ProbeKit kit, ServerSubLevelContainer c, SolarSystem solar) {
        var id = kit.flight().id();
        if (solar.users.remove(id) && c.getSubLevel(id) instanceof ServerSubLevel body) {
            c.removeForceLoadTicket(body, Workshop.TICKET, "kit");
            c.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        }
    }

    static String label(ProbeKit kit) {
        var label = kit.computer().getLabel();
        check(label == null || !label.startsWith("ERROR"), "Onboard Lua: " + label);
        return label == null ? "" : label;
    }

    static void log(String format, Object... args) {
        LogUtils.getLogger().info(String.format(Locale.ROOT, format, args));
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("Deep cruise: " + message);
    }
}
