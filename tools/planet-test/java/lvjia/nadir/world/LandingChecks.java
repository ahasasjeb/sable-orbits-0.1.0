package lvjia.nadir.world;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.satellite.LandingMission;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.FragmentPieces;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.EnumSet;

import static lvjia.nadir.satellite.LandingMission.Phase;

/** Run the player command on the generated satellite, with real gravity, propulsion and contact. */
final class LandingChecks {
    private static final EnumSet<Phase> observed = EnumSet.noneOf(Phase.class);
    private static ServerSubLevel original;
    private static double axis, eccentricity;
    private static int stopped;
    private static boolean lifted;
    private static int firstTrip;

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    static void start(ServerSubLevelContainer container, SolarSystem solar) {
        var server = container.getLevel().getServer();
        original = solar.find(container, Celestial.SATELLITE);
        axis = solar.flight.radius();
        eccentricity = solar.flight.eccentricity();
        check(original != null && OrbitalSpace.active(original), "Satellite missing before flight");
        startAt(container, solar, new Vec3(.5, 100, .5));
        server.tickRateManager().requestGameToSprint(12000);
    }

    private static void startAt(ServerSubLevelContainer container, SolarSystem solar, Vec3 site) {
        var server = container.getLevel().getServer();
        observed.clear();
        stopped = 0;
        lifted = false;
        var source = server.createCommandSourceStack().withPosition(site);
        server.getCommands().performPrefixedCommand(source, "sableorbit mission landing");
        check(solar.flight.onMission(), "Could not start landing");
        var plan = solar.flight.landing();
        server.getCommands().performPrefixedCommand(source, "sableorbit mission landing");
        check(solar.flight.landing() == plan, "Duplicate start replaced active mission");
    }

    static boolean tick(ServerSubLevelContainer container, SolarSystem solar, int ticks) {
        var level = container.getLevel();
        var ship = solar.find(container, Celestial.SATELLITE);
        var earth = solar.find(container, Celestial.EARTH);
        var flight = solar.flight;
        var plan = flight.landing();
        check(ship == original && ship.getUniqueId().equals(flight.id()) && container.collectForceLoadedSubLevels().contains(ship),
                "Satellite identity or loading ticket changed");
        check(FragmentPieces.mask(ship, Celestial.SATELLITE) == 7, "Lost hull or solar panel");
        var pipeline = container.physicsSystem().getPipeline();
        var p = Nadir.center(ship);
        var v = OrbitalSpace.velocity(ship, pipeline, new Vector3d());
        boolean orbit = OrbitalSpace.active(ship);
        double distance = p.distance(Nadir.center(earth));
        if (observed.add(plan.phase()))
            System.out.println("LANDER t=" + ticks + " " + plan.phase() + " orbit=" + orbit
                    + " distance=" + distance + " p=" + p + " v=" + v + " jets=" + flight.jets());
        if (plan.phase() == Phase.LANDED) {
            var local = earth.logicalPose().transformPositionInverse(new Vector3d(ship.logicalPose().position()));
            var pad = plan.pad();
            check(orbit && local.distance(pad.getX() + .5, pad.getY() + .5, pad.getZ() + .5) < 1.5,
                    "Lost the moving pad " + local + " " + pad);
            stopped++;
        }
        if (plan.phase() == Phase.ASCENT && orbit && distance > 75 && flight.jets() != 0) lifted = true;
        check(ticks - firstTrip < 6000 && plan.phase() != Phase.FAILED, "Flight failed in " + plan.phase());
        if (plan.phase() != Phase.COMPLETE) return false;
        check(orbit && stopped >= 60 && lifted && observed.size() == Phase.values().length - 1,
                "Incomplete flight " + observed + " dwell=" + stopped);
        check(flight.target().equals(earth.getUniqueId()) && flight.radius() == axis && flight.eccentricity() == eccentricity,
                "Reference orbit replaced");
        // Independent energy and angular momentum check against the saved ellipse.
        var r = p.sub(Nadir.center(earth));
        v.sub(OrbitalSpace.velocity(earth, pipeline, new Vector3d()));
        double mu = OrbitMath.SOLAR_G * (earth.getMassTracker().getMass() + ship.getMassTracker().getMass());
        double measuredAxis = 1 / (2 / r.length() - v.lengthSquared() / mu);
        double measuredE = v.cross(r.cross(v, new Vector3d()), new Vector3d()).div(mu).sub(r.normalize()).length();
        check(Math.abs(measuredAxis - axis) < .3 && Math.abs(measuredE - eccentricity) < .004,
                "Failed to recover ellipse a=" + measuredAxis + " e=" + measuredE);
        System.out.println("PLANETS_LANDING_OK ticks=" + (ticks - firstTrip) + " stopped=" + stopped
                + " site=" + plan.pad() + " a=" + measuredAxis + " e=" + measuredE);
        if (firstTrip == 0) {
            // A real player-built pad on a second face remains usable even
            // if this seed put a forest or an ocean at its centre.
            firstTrip = ticks;
            BlockPos pad = earth.getPlot().getCenterBlock().west(Celestial.EARTH.width() / 2);
            for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) {
                for (int x = 1; x <= 20; x++) level.setBlock(pad.offset(-x, y, z), Blocks.AIR.defaultBlockState(), 18);
                level.setBlock(pad.offset(0, y, z), Blocks.STONE.defaultBlockState(), 18);
            }
            var point = earth.logicalPose().position().add(earth.logicalPose().orientation()
                    .transform(new Vector3d(-64, 0, 0)), new Vector3d());
            startAt(container, solar, new Vec3(point.x, point.y, point.z));
            check(solar.flight.landing().pad().getX() < earth.getPlot().getCenterBlock().getX(), "Missed west pad");
            return false;
        }
        return true;
    }
}
