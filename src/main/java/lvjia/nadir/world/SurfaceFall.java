package lvjia.nadir.world;

import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.joml.Vector3d;

import java.util.List;

/** Measurements between accepted movement samples on the same moving planet. Not a movement validator. */
public final class SurfaceFall {
    public interface Holder { SurfaceFall nadir$surfaceFall(); }

    public static SurfaceFall of(ServerPlayer player) {
        return ((Holder) player).nadir$surfaceFall();
    }

    private static final List<AABB> UNIT_BOXES = List.of(new AABB(0, 0, 0, 1, 1, 1));
    private static final double REACH = SurfaceWalker.RADIUS + .035;
    private SubLevel previousBody;
    private final Vector3d previousLocal = new Vector3d();
    private Vec3 previousScene;
    private long previousTick;
    private boolean local, open;
    private double normalStep;
    private record Contact(BlockPos block, Vec3 scene) {}
    private Contact contact;

    public void begin(ServerPlayer p, double dx, double dy, double dz, boolean grounded) {
        local = open = false;
        contact = null;
        var surface = p.getAbilities().flying || p.isFallFlying() ? null : SurfaceWalker.surface(p);
        if (surface == null || p.touchingUnloadedChunk()) {
            previousBody = null;
            return;
        }
        var body = surface.body();
        var anchor = body.getPlot().getCenterBlock();
        var foot = new Vector3d(surface.local()).add(anchor.getX()+.5, anchor.getY()+.5, anchor.getZ()+.5);
        long tick = p.serverLevel().getGameTime();
        normalStep = 0;
        if (body == previousBody && tick >= previousTick && tick-previousTick <= 60) {
            // The server position *before* this accepted packet is either the previous sample
            // or that sample carried forward by the planet. An external teleport is neither.
            var before = p.position().subtract(dx, dy, dz);
            var carried = body.logicalPose().transformPosition(new Vector3d(previousLocal)
                    .add(anchor.getX()+.5, anchor.getY()+.5, anchor.getZ()+.5));
            if (before.distanceToSqr(previousScene) <= .0625 ||
                    before.distanceToSqr(carried.x, carried.y-SurfaceWalker.RADIUS, carried.z) <= .0625) {
                var midUp = PlanetAtlas.up(previousLocal).add(PlanetAtlas.up(surface.local()));
                if (midUp.lengthSquared() > 1e-10) {
                    normalStep = new Vector3d(surface.local()).sub(previousLocal).dot(midUp.normalize());
                    if (Math.abs(normalStep) < 1e-6) normalStep = 0;
                }
            }
        }
        previousBody = body;
        previousLocal.set(surface.local());
        previousScene = p.position();
        previousTick = tick;
        local = open = true;

        var cell = BlockPos.containing(foot.x, foot.y, foot.z);
        // The surface envelope extends beyond its solid plot. A fall check must not generate
        // a previously absent storage chunk just to look for water or a landing material.
        var chunk = p.serverLevel().getChunkSource().getChunkNow(cell.getX() >> 4, cell.getZ() >> 4);
        boolean ladder = false;
        if (p.fallDistance > 0 || normalStep < 0) {
            var base = SurfaceWalker.standingCell(foot, PlanetAtlas.up(surface.local()));
            var ladderChunk = (base.getX() >> 4) == (cell.getX() >> 4) && (base.getZ() >> 4) == (cell.getZ() >> 4)
                    ? chunk : p.serverLevel().getChunkSource().getChunkNow(base.getX() >> 4, base.getZ() >> 4);
            ladder = ladderChunk != null && ladderChunk.getBlockState(base).is(Blocks.LADDER);
        }
        if (ladder || (chunk != null && chunk.getFluidState(cell).is(FluidTags.WATER))
                || Atmosphere.giant(surface.planet().type()) && surface.altitude() < 0) {
            p.resetFallDistance();
            normalStep = 0;
        }
        if (grounded && p.fallDistance > 0) contact = contact(p.serverLevel(), surface, foot);
    }

    /** Match vanilla ordering: a small outward contact correction must not erase the fall before landing. */
    public void afterLandingCheck(ServerPlayer p) {
        if (open && normalStep > 0) p.resetFallDistance();
    }

    public boolean usesLocalAxis() { return local; }
    public double vertical(double vanilla) { return open ? normalStep : vanilla; }
    public BlockPos support(BlockPos vanilla) { return contact == null ? vanilla : contact.block; }
    public Vec3 impact() { return contact == null ? null : contact.scene; }
    public void end() { open = false; contact = null; }

    /** Use the same foot radius and support normal as SurfaceWalker, including real partial blocks. */
    private static Contact contact(ServerLevel level, PlanetAtlas surface, Vector3d foot) {
        var up = PlanetAtlas.up(surface.local());
        double closest = REACH*REACH;
        BlockPos best = null;
        var localPoint = new Vector3d();
        for (int x=Mth.floor(foot.x-REACH);x<=Mth.floor(foot.x+REACH);x++)
            for (int y=Mth.floor(foot.y-REACH);y<=Mth.floor(foot.y+REACH);y++)
                for (int z=Mth.floor(foot.z-REACH);z<=Mth.floor(foot.z+REACH);z++) {
                    var pos = new BlockPos(x,y,z);
                    var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    if (chunk == null) continue;
                    var shape = chunk.getBlockState(pos).getCollisionShape(level,pos);
                    if (shape.isEmpty()) continue;
                    for (var box : shape==Shapes.block() ? UNIT_BOXES : shape.toAabbs()) {
                        double cx=Math.clamp(foot.x,x+box.minX,x+box.maxX);
                        double cy=Math.clamp(foot.y,y+box.minY,y+box.maxY);
                        double cz=Math.clamp(foot.z,z+box.minZ,z+box.maxZ);
                        double nx=foot.x-cx, ny=foot.y-cy, nz=foot.z-cz;
                        double d2=nx*nx+ny*ny+nz*nz, dot=nx*up.x+ny*up.y+nz*up.z;
                        if (d2 < 1e-14 || d2 > closest || dot <= .5*Math.sqrt(d2)) continue;
                        closest=d2;
                        best=pos;
                        localPoint.set(cx,cy,cz);
                    }
                }
        if (best == null) return null;
        var scene=surface.body().logicalPose().transformPosition(localPoint);
        return new Contact(best,new Vec3(scene.x,scene.y,scene.z));
    }
}
