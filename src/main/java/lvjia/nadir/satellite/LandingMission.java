package lvjia.nadir.satellite;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetTravel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import org.joml.Vector3d;

import java.util.Locale;
import java.util.UUID;

/** A powered round trip for the generated Earth satellite. Its saved ellipse
 * remains the return target throughout the manoeuvre. */
public final class LandingMission {
    public enum Phase { TRANSFER, DESCENT, LANDED, ASCENT, REJOIN, VERIFY, COMPLETE, FAILED }

    private static final int TIMEOUT = 300 * 20;
    private static final int DWELL = 3 * 20;
    private static final int VERIFY_TIME = 5 * 20;
    private static final double TRANSFER_HEIGHT = 62;
    private final BlockPos pad;
    private final Direction face;
    private final long start;
    private final UUID pilot;
    private Phase phase = Phase.TRANSFER;
    private long stableSince = -1;
    private long elapsed;
    private final Vector3d aim = new Vector3d();
    private final Vector3d relative = new Vector3d();
    private final Vector3d drift = new Vector3d();

    private LandingMission(BlockPos pad, Direction face, long start, UUID pilot) {
        this.pad = pad;
        this.face = face;
        this.start = start;
        this.pilot = pilot;
    }

    public BlockPos pad() { return pad; }
    public Phase phase() { return phase; }
    public boolean active() { return phase != Phase.COMPLETE && phase != Phase.FAILED; }
    boolean steering() { return active() && phase != Phase.VERIFY; }

    public String mode() {
        return phase.name().toLowerCase(Locale.ROOT);
    }

    Vector3d up(ServerSubLevel ship) {
        var level = ship.getLevel();
        var container = SubLevelContainer.getContainer(level);
        var earth = Nadir.system(level, container).find(container, Celestial.EARTH);
        var up = new Vector3d(face.getStepX(), face.getStepY(), face.getStepZ());
        return earth == null ? up : earth.logicalPose().orientation().transform(up);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("pad", pad.asLong());
        tag.putString("face", face.name());
        tag.putLong("start", start);
        tag.putString("phase", phase.name());
        tag.putLong("elapsed", elapsed);
        if (pilot != null) tag.putUUID("pilot", pilot);
        return tag;
    }

    static LandingMission load(CompoundTag tag) {
        var flight = new LandingMission(BlockPos.of(tag.getLong("pad")), Direction.valueOf(tag.getString("face")), tag.getLong("start"),
                tag.hasUUID("pilot") ? tag.getUUID("pilot") : null);
        flight.phase = Phase.valueOf(tag.getString("phase"));
        flight.elapsed = tag.getLong("elapsed");
        // Contact and orbital stability must be measured again after loading.
        return flight;
    }

    public static int command(CommandSourceStack source, ServerSubLevelContainer container, SolarSystem system,
                              boolean start) {
        var flight = system.flight;
        var level = container.getLevel();
        if (!start || flight.onMission()) {
            var current = flight.landing();
            if (current == null) return fail(source, "idle");
            source.sendSuccess(current::status, false);
            return start ? 0 : 1;
        }
        var ship = system.find(container, Celestial.SATELLITE);
        var earth = system.find(container, Celestial.EARTH);
        if (ship == null || earth == null || ship.getMassTracker().isInvalid() || !OrbitalSpace.active(ship)
                || !earth.getUniqueId().equals(flight.target()) || !flight.mission.equals("orbit")
                || Nadir.center(ship).distance(Nadir.center(earth)) > 150) return fail(source, "earth");
        double mass = ship.getMassTracker().getMass();
        if (mass * 4 > StationKeeping.MAX_FORCE || flight.power.charge < 12_000) return fail(source, "power");
        var pos = source.getPosition();
        var surface = PlanetAtlas.near(level, pos.x, pos.y, pos.z);
        var face = surface != null && surface.body() == earth ? PlanetAtlas.normal(surface.local()) : Direction.UP;
        var center = earth.getPlot().getCenterBlock().relative(face, Celestial.EARTH.width() / 2);
        var site = findPad(level, face, center);
        if (site == null) return fail(source, "site");
        var player = source.getPlayer();
        var plan = new LandingMission(site, face, level.getGameTime(), player == null ? null : player.getUUID());
        flight.startLanding(plan);
        source.sendSuccess(plan::status, false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String reason) {
        source.sendFailure(Component.translatable("satellite.mission." + reason));
        return 0;
    }

    private static BlockPos findPad(ServerLevel level, Direction face, BlockPos center) {
        var right = face.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        var forward = face.getAxis() == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
        for (var column : BlockPos.spiralAround(center.relative(face, 20), 24, right, forward)) {
            var candidate = PlanetTravel.top(level, column, face, 32);
            if (candidate != null && clear(level, candidate, face)) return candidate;
        }
        return null;
    }

    private static boolean clear(ServerLevel level, BlockPos pad, Direction face) {
        int x = 1 - Math.abs(face.getStepX()), y = 1 - Math.abs(face.getStepY()), z = 1 - Math.abs(face.getStepZ());
        for (var cell : BlockPos.betweenClosed(pad.offset(-x, -y, -z), pad.offset(x, y, z))) {
            var block = level.getBlockState(cell);
            if (block.is(BlockTags.LEAVES) || !block.getFluidState().isEmpty() || !block.isFaceSturdy(level, cell, face)) return false;
            for (int h = 1; h <= 36; h++) {
                var at = cell.relative(face, h);
                if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()) return false;
            }
        }
        return true;
    }

    public Component status() {
        return Component.translatable("satellite.mission.status", Component.translatable("satellite.mission." + mode()),
                face.getName(), pad.getX(), pad.getY(), pad.getZ(), elapsed / 20);
    }

    private void advance(Satellite flight, ServerLevel level, Phase next) {
        phase = next;
        stableSince = -1;
        flight.dirty();
        LogUtils.getLogger().info("Satellite {} {} tick={} site={} charge={}", flight.id(), phase, elapsed, pad, flight.power.charge);
        var player = pilot == null ? null : level.getServer().getPlayerList().getPlayer(pilot);
        if (player != null) player.sendSystemMessage(status());
    }

    private boolean stable(boolean condition, long now, int ticks) {
        if (!condition) stableSince = -1;
        else if (stableSince < 0) stableSince = now;
        return stableSince >= 0 && now - stableSince >= ticks;
    }

    void update(Satellite flight, ServerSubLevel body, ServerSubLevel earth, PhysicsPipeline pipeline) {
        var level = body.getLevel();
        long now = level.getGameTime();
        elapsed = now - start;
        if (elapsed > TIMEOUT) {
            advance(flight, level, Phase.FAILED);
            return;
        }
        relative.set(Nadir.center(body)).sub(Nadir.center(earth));
        OrbitalSpace.velocity(body, pipeline, drift).sub(OrbitalSpace.velocity(earth, pipeline, aim));
        switch (phase) {
            case TRANSFER, DESCENT, LANDED -> {
                overhead(earth, phase == Phase.TRANSFER ? TRANSFER_HEIGHT : landingHeight(body));
                var spin = pipeline.getAngularVelocity(earth, new Vector3d());
                drift.sub(spin.cross(relative));
                if (phase == Phase.TRANSFER && relative.distanceSquared(aim) < .04 && drift.lengthSquared() < .25) {
                    advance(flight, level, clear(level, pad, face) ? Phase.DESCENT : Phase.FAILED);
                } else if (phase == Phase.DESCENT && stable(relative.distanceSquared(aim) < .02 && drift.lengthSquared() < .04, now, 8)) {
                    advance(flight, level, Phase.LANDED);
                } else if (phase == Phase.LANDED && now - stableSince >= DWELL && stableSince >= 0) {
                    advance(flight, level, Phase.ASCENT);
                } else if (phase == Phase.LANDED && stableSince < 0) stableSince = now;
            }
            case ASCENT -> {
                if (relative.length() > 119) advance(flight, level, Phase.REJOIN);
            }
            case REJOIN -> {
                target(flight);
                if (relative.distanceSquared(aim) < .04 && drift.lengthSquared() < .04) {
                    flight.resume();
                    advance(flight, level, Phase.VERIFY);
                }
            }
            case VERIFY -> {
                target(flight);
                boolean inPosition = relative.distanceSquared(aim) < .01;
                double rate = StationKeeping.rate(Celestial.EARTH, earth.getMassTracker().getMass(),
                        body.getMassTracker().getMass(), flight.radius);
                double k = rate * flight.radius / Math.sqrt(1 - flight.eccentricity * flight.eccentricity);
                aim.set(-Math.sin(flight.phase), 0, flight.eccentricity + Math.cos(flight.phase))
                        .mul(k).rotateX(-flight.inclination).rotateY(-flight.node);
                if (stable(inPosition && drift.distanceSquared(aim) < .0004, now, VERIFY_TIME))
                    advance(flight, level, Phase.COMPLETE);
            }
            default -> { }
        }
    }

    private double landingHeight(ServerSubLevel ship) {
        return .5 + ship.getMassTracker().getCenterOfMass().y() - ship.getPlot().getBoundingBox().minY();
    }

    private void overhead(ServerSubLevel earth, double height) {
        var pose = earth.logicalPose();
        aim.set(pad.getX() + .5, pad.getY() + .5, pad.getZ() + .5).sub(pose.rotationPoint())
                .add(face.getStepX() * height, face.getStepY() * height, face.getStepZ() * height);
        pose.orientation().transform(aim);
    }

    private void target(Satellite flight) {
        double r = StationKeeping.orbitRadius(flight.radius, flight.eccentricity, flight.phase);
        aim.set(r * Math.cos(flight.phase), 0, r * Math.sin(flight.phase))
                .rotateX(-flight.inclination).rotateY(-flight.node);
    }

    // Bend long transfers around the Earth. The chord to each intermediate
    // point subtends at most 30 degrees, even for an antipodal landing site.
    private void approach(Vector3d position, double maxSpeed) {
        if (position.angle(aim) > Math.PI / 6) {
            var axis = position.cross(aim, new Vector3d());
            if (axis.lengthSquared() < 1e-12) {
                if (Math.abs(position.y) < .9 * position.length()) axis.set(0, 1, 0);
                else axis.set(1, 0, 0);
                axis.orthogonalize(position);
            }
            axis.normalize();
            double radius = aim.length();
            aim.set(position).normalize(radius).rotateAxis(Math.PI / 6, axis.x, axis.y, axis.z);
        }
        aim.sub(position).mul(1.1);
        if (aim.lengthSquared() > maxSpeed * maxSpeed) aim.normalize(maxSpeed);
    }

    void steer(Satellite flight, ServerSubLevel ship, ServerSubLevel earth, PhysicsPipeline pipeline, Vector3d position,
               Vector3d velocity, Vector3d gravity, Vector3d force, double mass) {
        relative.set(position).sub(Nadir.center(earth));
        if (phase == Phase.REJOIN) {
            target(flight);
            approach(relative, 14);
            aim.add(OrbitalSpace.velocity(earth, pipeline, drift));
            force.set(aim).sub(velocity).mul(3);
        } else {
            boolean landing = phase == Phase.DESCENT || phase == Phase.LANDED;
            overhead(earth, landing ? landingHeight(ship) - .04 : TRANSFER_HEIGHT);
            approach(relative, landing ? 7 : 14);
            var surface = PlanetTravel.surfaceVelocity(pipeline, earth, position).mul(20);
            aim.add(surface);
            // Inertial acceleration of a path fixed to the rotating landing
            // site: 2ω×v_relative + ω×(ω×r). Without this the last part of a
            // vertical approach drifts sideways over the moving pad.
            var spin = pipeline.getAngularVelocity(earth, new Vector3d());
            var transport = drift.set(velocity).mul(2).sub(surface)
                    .sub(OrbitalSpace.velocity(earth, pipeline, new Vector3d()));
            force.set(aim).sub(velocity).mul(3).add(spin.cross(transport));
        }
        force.sub(gravity).mul(mass);
    }

}
