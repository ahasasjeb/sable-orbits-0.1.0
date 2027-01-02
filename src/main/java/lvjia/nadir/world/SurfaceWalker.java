package lvjia.nadir.world;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.rail.PlanetCartTrack;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Walk in the actual plot. A rounded foot can pivot over a convex voxel edge
 * while the head and torso continue to collide with overhangs. */
public final class SurfaceWalker {
    public static final double RADIUS = .3;
    private static final AABB UNIT = new AABB(0, 0, 0, 1, 1, 1);
    private SubLevel support;
    private final Vector3d position = new Vector3d();
    private final Vector3d velocity = new Vector3d();
    private final Quaterniond rotation = new Quaterniond();
    private Vec3 last;

    public static PlanetAtlas surface(Player player) {
        if (player.isPassenger() || player.isSleeping() || player.isSpectator() || !PlanetaryWorld.isSurface(player.level())
                || GravityFields.active(player)) return null;
        var surface = PlanetAtlas.near(player);
        if (surface == null) return null;
        var vehicle = Sable.HELPER.getTrackingOrVehicleSubLevel(player);
        return vehicle == null || vehicle == surface.body() ? surface : null;
    }

    public static Vector3d interpolatedUp(PlanetAtlas surface, Player player, float partial) {
        var up = surface.worldUp();
        if (partial >= 1) return up;
        var body = surface.body();
        var center = body.getPlot().getCenterBlock();
        var old = body.lastPose().transformPositionInverse(new Vector3d(player.xo, player.yo + RADIUS, player.zo))
                .sub(center.getX() + .5, center.getY() + .5, center.getZ() + .5);
        if (old.distanceSquared(surface.local()) > 4) return up;
        var previous = body.lastPose().orientation().transform(PlanetAtlas.up(old));
        return previous.lerp(up, partial).normalize();
    }

    public static Vec3 eyeOffset(Player player, float partial) {
        var surface = surface(player);
        if (surface == null) return Vec3.ZERO;
        var up = interpolatedUp(surface, player, partial).sub(0, 1, 0).mul(player.getEyeHeight() - RADIUS);
        return new Vec3(up.x, up.y, up.z);
    }

    /** The walker already clears the current capsule. Test only the extra
     * headroom when standing up, along the same axis used for movement. */
    public static boolean fits(Player player, PlanetAtlas surface, float height) {
        double extra = height - player.getBbHeight();
        if (extra <= 0) return true;
        var up = PlanetAtlas.up(surface.local());
        var head = surface.body().logicalPose().transformPositionInverse(vector(player.position()).add(0, RADIUS, 0))
                .fma(player.getBbHeight() - 2 * RADIUS, up);
        var probe = new Vector3d(head);
        move(player.level(), probe, new Vector3d(up).mul(extra), up, 2 * RADIUS);
        return probe.distanceSquared(head.fma(extra, up)) < 1e-12;
    }

    // Repeatedly feeding the quantized vanilla look vector back into aim()
    // accumulates a turn even when the mouse stays still.
    private static Vector3d lookDirection(float pitch, float yaw) {
        return new Vector3d(0, 0, 1).rotateX(Math.toRadians(pitch)).rotateY(Math.toRadians(-yaw));
    }

    // Interpolate directions instead of yaw angles when crossing a world pole.
    public static Vector3d interpolatedLook(Player player, float partial) {
        return lookDirection(player.xRotO, player.yRotO)
                .lerp(lookDirection(player.getXRot(), player.getYRot()), partial);
    }

    /** Keep vanilla yaw and pitch in world space for networking, picking and projectiles. */
    public static boolean turn(Player player, double horizontal, double vertical) {
        Vector3d up;
        if (player.getVehicle() instanceof AbstractMinecart cart) {
            // Sable stores a seated player's yaw/pitch in the carrier's frame. Rotate mouse
            // input about the rail face there; Sable applies the host's rotation once later.
            var frame = PlanetCartTrack.frame(cart);
            if (frame == null || frame == SurfaceFrame.TOP) return false;
            up = new Vector3d(frame.up.step());
        } else {
            var surface = surface(player);
            if (surface == null) return false;
            up = surface.worldUp();
        }
        var look = lookDirection(player.getXRot(), player.getYRot())
                .rotateAxis(Math.toRadians(-.15 * horizontal), up.x, up.y, up.z);
        double pitch = Math.asin(Math.clamp(look.dot(up), -1, 1));
        double target = Math.clamp(pitch - Math.toRadians(.15 * vertical), -1.569, 1.569);
        tangent(look, up).mul(Math.cos(target)).fma(Math.sin(target), up);
        aim(player, look, true);
        return true;
    }

    private static Vector3d tangent(Vector3d look, Vector3d up) {
        look.fma(-look.dot(up), up);
        if (look.lengthSquared() < 1e-10) look.orthogonalize(up);
        return look.normalize();
    }

    // Both hands use viewYaw - interpolated yBob. Keep the view on the same
    // revolution as the player, including frames either side of +/-180°.
    public static float continuousYaw(Vector3d look, float reference) {
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        return reference + Mth.wrapDegrees(yaw - reference);
    }

    private static void aim(Player player, Vector3d look, boolean mouse) {
        float yaw = continuousYaw(look, player.getYRot());
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z)));
        if (mouse) {
            player.yRotO += yaw - player.getYRot();
            player.xRotO += pitch - player.getXRot();
        }
        player.setYRot(yaw);
        player.setXRot(pitch);
    }

    private static Vector3d vector(Vec3 value) {
        return new Vector3d(value.x, value.y, value.z);
    }

    /** Vanilla tests climbability at the base of the player. Our position is the
     * centre of the rounded foot; sample just inside its bottom in the plot. */
    static BlockPos standingCell(Vector3d foot, Vector3d up) {
        double d = RADIUS - 1e-5;
        return BlockPos.containing(foot.x - d * up.x, foot.y - d * up.y, foot.z - d * up.z);
    }

    public boolean travel(Player player, Vec3 input, boolean jumping) {
        var surface = surface(player);
        var movement = (EntityMovementExtension) player;
        if (surface == null) {
            if (support != null && Sable.HELPER.getTrackingSubLevel(player) == support) {
                movement.sable$setTrackingSubLevel(null);
            }
            support = null;
            return false;
        }
        var body = surface.body();
        var pose = body.logicalPose();
        var anchor = body.getPlot().getCenterBlock();
        var origin = new Vector3d(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
        if (support != body || last.distanceToSqr(player.position()) > 1) {
            support = body;
            position.set(surface.local()).add(origin);
            // The initial client pose can lag a freshly teleported player by
            // several ticks. Resolve an embedded foot against the live blocks.
            var outward = PlanetAtlas.normal(surface.local());
            var cell = BlockPos.containing(position.x, position.y, position.z);
            for (int i = 0; i < surface.planet().side(); i++) {
                var state = player.level().getBlockState(cell);
                if (!state.isCollisionShapeFullBlock(player.level(), cell)) break;
                int axis = outward.getAxis().ordinal();
                double sign = outward.getAxisDirection().getStep();
                double edge = cell.get(outward.getAxis()) + .5 + sign * (.5 + RADIUS);
                position.setComponent(axis, edge);
                cell = cell.relative(outward);
            }
            rotation.set(pose.orientation());
            velocity.set(vector(player.getDeltaMovement()));
            rotation.transformInverse(velocity);
        }
        var oldUp = PlanetAtlas.up(position.sub(origin, new Vector3d()));
        var look = rotation.transformInverse(lookDirection(player.getXRot(), player.getYRot()));
        var forward = tangent(new Vector3d(look), oldUp);
        var left = oldUp.cross(forward, new Vector3d());
        boolean flying = player.getAbilities().flying;
        var wish = forward.mul(input.z).fma(input.x, left);
        if (flying) wish.fma((jumping ? 1 : 0) - (player.isShiftKeyDown() ? 1 : 0), oldUp);
        if (wish.lengthSquared() > 1) wish.normalize();
        boolean onLadder = false;
        if (flying) {
            velocity.lerp(wish.mul(player.getAbilities().getFlyingSpeed() * (player.isSprinting() ? 18 : 10)), .55);
        } else {
            double normalSpeed = velocity.dot(oldUp);
            velocity.fma(-normalSpeed, oldUp);
            velocity.lerp(wish.mul(player.getSpeed() * 2.16), player.onGround() ? .62 : .12);
            var fluid = player.level().getFluidState(BlockPos.containing(position.x, position.y, position.z));
            if (!fluid.isEmpty()) normalSpeed = jumping ? .17 : Math.max(-.12, normalSpeed - .02);
            else if (jumping && player.onGround()) normalSpeed = .42;
            // Just establish contact. A full gravity step can catch adjacent
            // voxel seams before the supporting face is resolved.
            else if (player.onGround()) normalSpeed = -1e-6;
            else normalSpeed -= .08 * surface.gravity();
            if (Atmosphere.giant(surface.planet().type()) && surface.altitude() < 0) {
                double drag = Atmosphere.terrain(surface.planet().type(), surface.altitude()).drag();
                normalSpeed *= 1 - .65 * drag;
                player.resetFallDistance();
            }
            var base = standingCell(position, oldUp);
            onLadder = player.level().getBlockState(base).is(Blocks.LADDER);
            if (onLadder) {
                // Keep sliding and sneaking relative to local gravity, not world Y.
                normalSpeed = Math.max(normalSpeed, player.isSuppressingSlidingDownLadder() ? 0 : -.15);
                // Limit each tangent component just as vanilla limits X and Z.
                var frame = SurfaceFrame.at(anchor, base);
                var east = tangent(new Vector3d(frame.east.getStepX(), frame.east.getStepY(), frame.east.getStepZ()), oldUp);
                var south = east.cross(oldUp, new Vector3d());
                double x = Math.clamp(velocity.dot(east), -.15, .15);
                double z = Math.clamp(velocity.dot(south), -.15, .15);
                velocity.set(east).mul(x).fma(z, south);
                player.resetFallDistance();
            }
            velocity.fma(Math.max(-3, normalSpeed), oldUp);
        }
        // resolve() removes the velocity into actual colliders. A rejected
        // tangent component is the local equivalent of vanilla horizontalCollision:
        // pressing air in the same ladder cell must not make the player climb.
        var beforeLadderMove = onLadder ? new Vector3d(velocity) : null;
        boolean grounded = move(player.level(), position, velocity, oldUp, player.getBbHeight());
        boolean climb = false;
        if (onLadder) {
            beforeLadderMove.sub(velocity);
            beforeLadderMove.fma(-beforeLadderMove.dot(oldUp), oldUp);
            climb = jumping || beforeLadderMove.lengthSquared() > 1e-10;
        }
        var nextUp = PlanetAtlas.up(position.sub(origin, new Vector3d()));
        if (!grounded && player.onGround() && !jumping && !flying) {
            // A tangent step can leave a convex ridge, especially on a light moon.
            // Require real contact within step height before following the turn.
            var probe = new Vector3d(position);
            if (move(player.level(), probe, new Vector3d(nextUp).mul(-.22), nextUp, player.getBbHeight())) {
                position.set(probe);
                nextUp = PlanetAtlas.up(position.sub(origin, new Vector3d()));
                grounded = true;
            }
        }
        var turn = new Quaterniond().rotationTo(oldUp, nextUp);
        turn.transform(look);
        if (grounded) {
            velocity.fma(-velocity.dot(oldUp), oldUp);
            turn.transform(velocity);
        }
        if (climb && player.level().getBlockState(standingCell(position, nextUp)).is(Blocks.LADDER)) {
            velocity.fma(.2 - velocity.dot(nextUp), nextUp);
            grounded = false;
        }
        rotation.set(pose.orientation());
        aim(player, rotation.transform(look), false);
        var world = pose.transformPosition(new Vector3d(position));
        player.setPos(world.x, world.y - RADIUS, world.z);
        last = player.position();
        var speed = rotation.transform(velocity, new Vector3d());
        player.setDeltaMovement(speed.x, speed.y, speed.z);
        player.setOnGround(grounded && !flying);
        player.verticalCollisionBelow = player.onGround();
        player.verticalCollision = player.onGround();
        if (grounded) player.resetFallDistance();
        movement.sable$setTrackingSubLevel(body);
        return true;
    }

    /** Sweep in increments smaller than the foot radius. Only the handful of
     * plot cells touching each sphere are queried, including player edits. */
    static boolean move(Level level, Vector3d foot, Vector3d velocity, Vector3d up, double height) {
        int steps = Math.clamp((int) Math.ceil(velocity.length() / .15), 1, 32);
        boolean grounded = false;
        var cell = new BlockPos.MutableBlockPos();
        var point = new Vector3d();
        var normal = new Vector3d();
        int intervals = Math.max(1, (int) Math.ceil((height - 2 * RADIUS) / .4));
        for (int step = 0; step < steps; step++) {
            foot.fma(1.0 / steps, velocity);
            for (int i = 0; i <= intervals; i++) {
                point.set(foot).fma(i * (height - 2 * RADIUS) / intervals, up);
                for (int x = Mth.floor(point.x - RADIUS); x <= Mth.floor(point.x + RADIUS); x++) {
                    for (int y = Mth.floor(point.y - RADIUS); y <= Mth.floor(point.y + RADIUS); y++) {
                        for (int z = Mth.floor(point.z - RADIUS); z <= Mth.floor(point.z + RADIUS); z++) {
                            cell.set(x, y, z);
                            var state = level.getBlockState(cell);
                            if (state.isAir()) continue;
                            var shape = state.getCollisionShape(level, cell);
                            if (shape == Shapes.block()) {
                                grounded |= resolve(cell, UNIT, point, normal, foot, velocity, up);
                            } else if (!shape.isEmpty()) {
                                for (var box : shape.toAabbs()) {
                                    grounded |= resolve(cell, box, point, normal, foot, velocity, up);
                                }
                            }
                        }
                    }
                }
            }
        }
        return grounded;
    }

    private static boolean resolve(BlockPos cell, AABB box, Vector3d point, Vector3d normal,
                                   Vector3d foot, Vector3d velocity, Vector3d up) {
        double x = point.x - cell.getX(), y = point.y - cell.getY(), z = point.z - cell.getZ();
        normal.set(x - Math.clamp(x, box.minX, box.maxX), y - Math.clamp(y, box.minY, box.maxY),
                z - Math.clamp(z, box.minZ, box.maxZ));
        double d2 = normal.lengthSquared();
        if (d2 >= RADIUS * RADIUS || d2 < 1e-14) return false;
        double distance = Math.sqrt(d2);
        normal.div(distance);
        double support = normal.dot(up);
        double correction = RADIUS - distance;
        if (support > .5) {
            // At a ridge the foot's up and the contact normal disagree.
            // Undo the downward step along up so it cannot drive us sideways.
            correction /= support;
            normal.set(up);
        }
        foot.fma(correction, normal);
        point.fma(correction, normal);
        velocity.fma(-Math.min(0, velocity.dot(normal)), normal);
        return support > .5;
    }
}
