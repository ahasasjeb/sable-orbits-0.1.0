package lvjia.nadir.client;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.world.PlanetAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.level.ChunkPos;

/** The visible terrain beside a moving planet lives in its plot, not in a
 * physical-world chunk at the projectile's current scene coordinates. */
public final class SurfaceProjectileVisibility {
    private SurfaceProjectileVisibility() {}

    public static boolean hasCompiledSupport(Entity entity) {
        if (!(entity instanceof ThrowableItemProjectile) || !supported(entity.getType()) || entity.isRemoved()) return false;
        var ground = PlanetAtlas.near(entity);
        if (ground == null || !(ground.body() instanceof ClientSubLevel body) || body.isRemoved()) return false;
        var mesh = body.getRenderData();
        if (mesh == null) return false;
        var plot = body.getPlot();
        var center = plot.getCenterBlock();
        var local = ground.local();
        var cell = BlockPos.containing(center.getX()+.5+local.x, center.getY()+.5+local.y, center.getZ()+.5+local.z);
        var inward = PlanetAtlas.normal(local).getOpposite();
        // In clear air the thrown item can leave the floor's mesh section.
        // Accept the first actual compiled section at most two sections inward.
        // An unknown or uncompiled nonempty section is not evidence of a view-ready
        // surface; do not skip over possible occluding geometry in it.
        for (int depth=0; depth<=2; depth++, cell=cell.relative(inward,16)) {
            var s=SectionPos.of(cell);
            if (mesh.isSectionCompiled(s.x(),s.y(),s.z())) return true;
            if (depth == 2) break;
            var chunk=plot.getChunk(plot.toLocal(new ChunkPos(cell)));
            if (chunk == null || chunk.isOutsideBuildHeight(cell)
                    || !chunk.getSection(chunk.getSectionIndex(cell.getY())).hasOnlyAir()) return false;
        }
        return false;
    }

    static boolean supported(EntityType<?> type) {
        return type == EntityType.SNOWBALL || type == EntityType.EGG || type == EntityType.ENDER_PEARL
                || type == EntityType.POTION || type == EntityType.EXPERIENCE_BOTTLE;
    }
}
