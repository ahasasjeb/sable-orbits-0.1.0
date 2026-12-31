package lvjia.nadir.world;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3d;

/** Explicit command and spawn placement. Ordinary movement stays in the orbital scene. */
public final class PlanetTravel {
    private PlanetTravel() {}

    public static boolean land(ServerPlayer player, Celestial type, Direction face) {
        var level = player.serverLevel().getServer().overworld();
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return false;
        var solar = Nadir.system(level, container);
        var body = solar.find(container, type);
        if (body == null || body.getMassTracker().isInvalid()) return false;
        var at = landingSite(body, type, face);
        if (at == null) return false;
        var pose = body.logicalPose();
        var up = new Vector3d(face.getStepX(), face.getStepY(), face.getStepZ());
        var feet = new Vector3d(at.getX() + .5, at.getY() + .5, at.getZ() + .5)
                .fma(.5 + SurfaceWalker.RADIUS + .6, up);
        pose.transformPosition(feet);
        var look = pose.orientation().transform(face.getAxis().isVertical()
                ? new Vector3d(0, 0, -1) : new Vector3d(0, 1, 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.asin(Math.clamp(look.y, -1, 1)));
        var chunk = new ChunkPos(BlockPos.containing(feet.x, feet.y, feet.z));
        level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT, chunk, 2, player.getId());
        player.teleportTo(level, feet.x, feet.y - SurfaceWalker.RADIUS, feet.z, yaw, pitch);
        var shift = OrbitalSpace.global(body, new Vector3d(pose.position())).y - pose.position().y;
        OrbitalSpace.setOffset(player, Math.rint(shift));
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(body);
        player.setDeltaMovement(Vec3.ZERO);
        player.setKnownMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.hurtMarked = true;
        syncFrame(player);
        return true;
    }

    /** Read the current plot, so placed blocks and mined holes affect arrivals. */
    public static BlockPos top(ServerLevel level, BlockPos start, Direction face, int depth) {
        var pos = start.mutable();
        for (int step = 0; step <= depth; step++, pos.move(face.getOpposite())) {
            var state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || !state.getCollisionShape(level, pos).isEmpty()) return pos.immutable();
        }
        return null;
    }

    private static BlockPos landingSite(ServerSubLevel body, Celestial type, Direction face) {
        var level = body.getLevel();
        var center = body.getPlot().getCenterBlock();
        // Start a descent above the one-bar cloud deck, even when the first
        // colliding block is dozens of blocks below the visible atmosphere.
        if (Atmosphere.giant(type)) return center.relative(face, type.width() / 2 + 3);
        var bounds = body.getPlot().getBoundingBox();
        int height = switch (face) {
            case UP -> bounds.maxY() - center.getY();
            case DOWN -> center.getY() - bounds.minY();
            case SOUTH -> bounds.maxZ() - center.getZ();
            case NORTH -> center.getZ() - bounds.minZ();
            case EAST -> bounds.maxX() - center.getX();
            case WEST -> center.getX() - bounds.minX();
        };
        var right = face.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        var forward = face.getAxis() == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
        var start = center.relative(face, height);
        var fallback = top(level, start, face, height);
        if (type != Celestial.EARTH) return fallback;
        for (var column : BlockPos.spiralAround(start, 56, right, forward)) {
            var at = top(level, column, face, height);
            if (at == null) continue;
            var block = level.getBlockState(at);
            if (block.isCollisionShapeFullBlock(level, at) && !block.is(BlockTags.LEAVES)
                    && block.getFluidState().isEmpty() && !block.is(BlockTags.LOGS)) return at;
        }
        return fallback;
    }

    public static Vector3d surfaceVelocity(PhysicsPipeline pipeline, ServerSubLevel body, Vector3d point) {
        var arm = point.sub(Nadir.center(body), new Vector3d());
        var spin = pipeline.getAngularVelocity(body, new Vector3d());
        return spin.cross(arm).add(OrbitalSpace.velocity(body, pipeline, new Vector3d())).div(20);
    }

    public static void syncFrame(ServerPlayer player) {
        var level = player.serverLevel();
        if (!PlanetaryWorld.isSurface(level)) return;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        var solar = Nadir.system(level, container);
        var frame = solar.snapshot(container);
        PacketDistributor.sendToPlayer(player, frame.near(OrbitalSpace.position(player), solar.dormant(), OrbitalSpace.offset(player)));
    }
}
