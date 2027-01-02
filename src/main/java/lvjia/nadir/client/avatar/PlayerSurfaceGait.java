package lvjia.nadir.client.avatar;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.client.rail.MinecartView;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import org.joml.Vector3d;

/** Tick measurements only. The model and the ordinary bob-view path share the same resolved stride. */
public final class PlayerSurfaceGait {
    public interface Access { PlayerSurfaceGait nadir$gait(); }
    public static PlayerSurfaceGait of(AbstractClientPlayer p) { return ((Access) p).nadir$gait(); }

    final SurfaceStride stride = new SurfaceStride();
    ClientSubLevel support;
    private int lastTick = Integer.MIN_VALUE;
    private float distance;
    private long footSection, contactSection;

    public boolean tick(AbstractClientPlayer p) {
        var atlas = SurfaceWalker.surface(p);
        if (atlas == null || !(atlas.body() instanceof ClientSubLevel body)) {
            support = null;
            return false;
        }
        if (support == body && lastTick == p.tickCount) return true;
        if (support != body || p.tickCount != lastTick + 1) stride.reset();
        support = body;
        lastTick = p.tickCount;
        Vector3d foot = atlas.local();
        if (!p.isLocalPlayer()) {
            var plot = ((EntityStickExtension) p).sable$getPlotPosition();
            if (plot != null && Sable.HELPER.getContaining(p.level(), plot) == body) {
                // RemotePlayer.aiStep already advanced the network interpolator in plot coordinates;
                // its world XYZ can still belong to the preceding sublevel pose.
                var anchor = body.getPlot().getCenterBlock();
                foot = new Vector3d(plot.x - anchor.getX() - .5, plot.y - anchor.getY() - .5, plot.z - anchor.getZ() - .5);
                foot.add(body.logicalPose().orientation().transformInverse(new Vector3d(0, SurfaceWalker.RADIUS, 0)));
            }
        }
        var relativeLook = body.logicalPose().orientation().transformInverse(SurfaceWalker.interpolatedLook(p, 1));
        var up = PlanetAtlas.up(foot);
        var center = body.getPlot().getCenterBlock();
        footSection = sectionAt(center, foot, up, 0);
        contactSection = sectionAt(center, foot, up, SurfaceWalker.RADIUS + .01);
        distance = (float) stride.sample(foot, up, relativeLook, p.attackAnim > 0);
        p.walkDist = p.walkDistO + distance * .6F;
        p.walkAnimation.update(Math.min(4F * distance, 1F), .4F);
        return true;
    }

    // The caller keeps its ordinary frustum/distance or server-readiness gate. If an empty
    // space column has no mesh, accept only a compiled section of this player's real
    // support. Check both sides of a section boundary at the rounded foot.
    public boolean hasCompiledSupport(AbstractClientPlayer p) {
        if (!p.isAlive() || p.isSleeping() || p.isSpectator()) return false;
        if (p.isPassenger()) return MinecartView.hasCompiledSeat(p);
        if (support == null || support.isRemoved() || lastTick != p.tickCount) return false;
        var mesh = support.getRenderData();
        if (mesh == null) return false;
        return mesh.isSectionCompiled(SectionPos.x(contactSection), SectionPos.y(contactSection), SectionPos.z(contactSection))
                || footSection != contactSection
                && mesh.isSectionCompiled(SectionPos.x(footSection), SectionPos.y(footSection), SectionPos.z(footSection));
    }

    static long sectionAt(BlockPos core, Vector3d foot, Vector3d up, double inset) {
        return SectionPos.asLong(Mth.floor(core.getX() + .5 + foot.x - inset * up.x) >> 4,
                Mth.floor(core.getY() + .5 + foot.y - inset * up.y) >> 4,
                Mth.floor(core.getZ() + .5 + foot.z - inset * up.z) >> 4);
    }

    public double bobSpeed(AbstractClientPlayer p, double vanilla) {
        return support != null && lastTick == p.tickCount ? distance : vanilla;
    }
}
