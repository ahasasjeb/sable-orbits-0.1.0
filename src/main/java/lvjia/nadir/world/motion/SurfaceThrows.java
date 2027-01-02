package lvjia.nadir.world.motion;

import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionContainer;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Handheld items use vanilla launch/impact logic, in the moving surface frame. */
public final class SurfaceThrows {
    private SurfaceThrows() {}

    /** Transient construction flag; an unnamed player drop isn't a block drop. */
    public interface Drop {
        void nadir$markSurfaceRelease();
        boolean nadir$consumeSurfaceRelease();
    }

    /** Native item types have different gravity (snowball .03, potion .05, XP bottle .07). */
    public interface Falling {
        double nadir$defaultThrowGravity();
    }

    private static Vec3 up(PlanetAtlas ground) {
        var n = ground.worldUp();
        return new Vec3(n.x, n.y, n.z);
    }

    /** Fluid is stored in the moving plot, not the vanilla chunk at the physical position. */
    public static boolean inPlotWater(Entity entity, PlanetAtlas ground) {
        var level = entity.level();
        // The small round projectile has no preferred face. Its bbox is anchored on
        // global -Y, so using its base would bias water contact on the opposite face.
        var center = entity.getBoundingBox().getCenter();
        var local = ground.body().logicalPose().transformPositionInverse(center);
        var cell = BlockPos.containing(local);
        var plot = ground.body().getPlot();
        var chunk = plot.getChunk(plot.toLocal(new ChunkPos(cell)));
        if (chunk == null || chunk.isOutsideBuildHeight(cell)) return false;
        var water = chunk.getFluidState(cell);
        if (!water.is(FluidTags.WATER)) return false;
        var up = SurfaceFrame.at(level, cell).up;
        var axis = up.getAxis();
        double fraction = local.get(axis) - cell.get(axis);
        if (up.getAxisDirection().getStep() < 0) fraction = 1 - fraction;
        if (fraction >= water.getHeight(level, cell)) return false;
        // Sable can explicitly keep an immersed compartment dry.
        var dry = WaterOcclusionContainer.getContainer(level);
        return dry == null || !dry.isOccluded(center);
    }

    public static void release(Projectile shot, Player player) {
        var ground = SurfaceWalker.surface(player);
        if (ground != null) shot.setPos(player.getEyePosition().subtract(up(ground).scale(.1f)));
    }

    /** Only the vertical part of vanilla's pitch bias changes. Keep its tangent, spread and speed. */
    static Vec3 loft(Vec3 look, Vec3 up, float pitchOffset) {
        if (pitchOffset == 0) return look;
        var h = Math.clamp(look.dot(up), -1, 1);
        return look.add(up.scale(Math.sin(Math.asin(h) - Math.toRadians(pitchOffset)) - h));
    }

    static Vec3 inherited(Vec3 movement, Vec3 up, boolean grounded) {
        return grounded ? movement.subtract(up.scale(movement.dot(up))) : movement;
    }

    /** One tick of translation + spin at this point. Re-basing Y is not physical motion. */
    public static Vec3 carry(SubLevel body, Vec3 point) {
        var local = body.logicalPose().transformPositionInverse(point);
        var change = point.subtract(body.lastPose().transformPosition(local));
        return new Vec3(change.x, change.y - Math.rint(change.y / OrbitalSpace.BAND) * OrbitalSpace.BAND, change.z);
    }

    public static boolean launch(Projectile shot, Player player, float pitch, float yaw,
                                 float pitchOffset, float speed, float spread) {
        var ground = SurfaceWalker.surface(player);
        if (ground == null) return false;
        var up = up(ground);
        var direction = loft(Vec3.directionFromRotation(pitch, yaw), up, pitchOffset);
        shot.shoot(direction.x, direction.y, direction.z, speed, spread);
        // Server known movement is the accepted player packet displacement following
        // Sable's tracking update. Include the moving surface itself exactly once.
        shot.setDeltaMovement(shot.getDeltaMovement()
                .add(inherited(player.getKnownMovement(), up, player.onGround()))
                .add(carry(ground.body(), shot.position())));
        return true;
    }

    public static void drop(ItemEntity item, Player player, boolean scatter) {
        if (item == null) return;
        // Even aboard a different Sable hull or in its gravity cabin this is a
        // player drop, not a block's random toss. Preserve that hull's native launch.
        ((Drop) item).nadir$markSurfaceRelease();
        OrbitalSpace.setOffset(item, OrbitalSpace.offset(player));
        var ground = SurfaceWalker.surface(player);
        if (ground == null) return;
        var up = up(ground);
        var look = scatter ? Vec3.ZERO : Vec3.directionFromRotation(player.getXRot(), player.getYRot()).scale(.3F);
        var residual = item.getDeltaMovement().subtract(look);
        // The player's networked look already is world-space. Rotate only the
        // random scatter/upward toss, not the aim. Airborne loot already follows
        // the body in PlanetaryWorld; unlike a projectile, don't add it again.
        var local = new Quaterniond().rotationTo(0, 1, 0, up.x, up.y, up.z)
                .transform(new Vector3d(residual.x, residual.y, residual.z));
        item.setPos(player.getEyePosition().subtract(up.scale(.3f)));
        item.setDeltaMovement(look.add(local.x, local.y, local.z));
    }
}
