package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3d;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** Real positive control: centers approach perpendicular to a one-block-thick mobile iron plate.
 * Ceres itself is tilted, so it must NOT be used as a proxy for a face-on, inelastic collision. */
final class PlaneTrial implements DeepCruiseServer.Trial {
    private final ProbeKit kit;
    private final ServerSubLevel wall;
    private final double initialWallVx;
    private boolean done;
    private double maxSignedX = -Double.MAX_VALUE;

    static PlaneTrial launch(ServerSubLevelContainer c, SolarSystem s) {
        var ceres = body(c, s, Celestial.CERES);
        var target = new Vector3d(ceres.center()).add(0, 0, 500);
        var pose = new Pose3d();
        pose.position().set(OrbitalSpace.local(c.getLevel(), target));
        var wall = (ServerSubLevel)c.allocateNewSubLevel(pose);
        wall.setName("nadir_flat_test_wall");
        c.addForceLoadTicket(wall, Workshop.TICKET, "kit");
        var plot = wall.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        var pivot = plot.getCenterBlock();
        for (int y = -3; y <= 3; y++) for (int z = -3; z <= 3; z++)
            c.getLevel().setBlock(pivot.offset(0, y, z), Blocks.IRON_BLOCK.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        var actual = wall.logicalPose();
        actual.position().set(target);
        actual.rotationPoint().set(wall.getMassTracker().getCenterOfMass());
        SolarSystem.initializeMotion(wall, c.physicsSystem().getPipeline(), new Vector3d(ceres.velocity()), new Vector3d());
        var v = new Vector3d(ceres.velocity()).add(2048, 0, 0);
        var origin = new Vector3d(target).add(-12*2048 - 26, 0, 0);
        String lua = "orbit.fly('freefall'); os.setComputerLabel('ballistic'); os.pullEvent('done')";
        return new PlaneTrial(wall, ProbeKit.launch(c, s, origin, v, startup(lua)), ceres.velocity().x);
    }

    private PlaneTrial(ServerSubLevel wall, ProbeKit kit, double initialWallVx) {
        this.wall = wall;
        this.kit = kit;
        this.initialWallVx = initialWallVx;
    }

    @Override public boolean sample(ServerSubLevelContainer c, SolarSystem s, int tick) {
        if (done) return true;
        if (!label(kit).equals("ballistic")) { check(tick < 170, "Wall probe did not start"); return false; }
        var w = s.contact(c, wall.getUniqueId());
        var k = s.contact(c, kit.flight().id());
        var at = new Vector3d(k.center()).sub(w.center());
        maxSignedX = Math.max(maxSignedX, at.x);
        if (tick < 285) return false;
        var v = new Vector3d(k.velocity()).sub(w.velocity());
        double transferred = w.velocity().x - initialWallVx;
        double expectedRecoil = 2048 * k.mass() / (k.mass() + w.mass());
        check(maxSignedX < -.2 && Math.abs(at.x + 2) < .45, "Crossed or never reached one-block plate");
        check(v.length() < .15 && Math.abs(transferred - expectedRecoil) < .25,
                "Face-on inelastic contact did not resolve or preserve momentum");
        check(kit.flight().power.propulsionConsumed == 0 && kit.flight().jets() == 0, "Unpowered probe burned fuel");
        log("DEEP_PLANE maxSignedX=%.5f finalRange=%.5f finalRelativeSpeed=%.5f mass=%.2f wallMass=%.2f recoil=%.5f expected=%.5f propulsionJ=%.4f",
                maxSignedX, at.length(), v.length(), k.mass(), w.mass(), transferred, expectedRecoil, kit.flight().power.propulsionConsumed);
        retire(kit,c,s);
        c.removeForceLoadTicket(wall, Workshop.TICKET, "kit");
        c.removeSubLevel(wall, SubLevelRemovalReason.REMOVED);
        done = true;
        return true;
    }
}
