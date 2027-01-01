package lvjia.nadir.world.weather;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.EarthTerrain;
import lvjia.nadir.world.PlanetAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.joml.Vector3d;

/** Rotating face columns. A scan touches only the loaded planet, parent blocks and
 * moving hulls intersecting this one short segment. Never go through Level#getChunk. */
final class WeatherColumns {
    private WeatherColumns() {}

    static Direction normal(Vector3d p) {
        // Match EarthTerrain/SurfaceFrame on cube seams (Y before X before Z).
        double x = Math.abs(p.x), y = Math.abs(p.y), z = Math.abs(p.z);
        if (y >= x && y >= z) return p.y >= 0 ? Direction.UP : Direction.DOWN;
        if (x >= z) return p.x >= 0 ? Direction.EAST : Direction.WEST;
        return p.z >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    static double ridge(Vector3d p, Direction up) {
        return switch (up.getAxis()) {
            case X -> Math.max(Math.abs(p.y), Math.abs(p.z));
            case Y -> Math.max(Math.abs(p.x), Math.abs(p.z));
            case Z -> Math.max(Math.abs(p.x), Math.abs(p.y));
        };
    }

    static PlanetWeather.Column resolve(Level level, PlanetAtlas atlas, Vector3d local, Direction up,
                                        double top, double bottom, float rain, float thunder, PlanetWeather.Sample sample) {
        var body = atlas.body();
        var plot = body.getPlot();
        var anchor = plot.getCenterBlock();
        var axis = up.getAxis().ordinal();
        var topLocal = new Vector3d(local).setComponent(axis, top * up.getAxisDirection().getStep())
                .add(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
        var a = new Vec3(topLocal.x, topLocal.y, topLocal.z);
        double depth = top - bottom;
        var b = a.add(-depth * up.getStepX(), -depth * up.getStepY(), -depth * up.getStepZ());

        var terrain = new LoadedRay(level, plot, a, b).hit();
        if (atlas.planet().type() == Celestial.EARTH) {
            var precipitation = earthBiome(level, atlas, local, up, anchor, terrain);
            sample = PlanetWeather.climate(Celestial.EARTH, precipitation, rain, thunder);
            if (sample.intensity() == 0) return new PlanetWeather.Column(sample, up, bottom, top);
        }

        // Reuse the terrain hit when looking for other obstructions: no part of a ship under the
        // terrain could be the first roof. Pose transforms preserve the segment parameter even with scale.
        double first = terrain == null ? 1 : terrain.fraction();
        var wa = body.logicalPose().transformPosition(a);
        var wb = body.logicalPose().transformPosition(a.lerp(b, first));
        if (first > 0 && !wa.equals(wb)) {
            double nearest = 1;
            var world = new LoadedRay(level, null, wa, wb).hit();
            if (world != null) nearest = world.fraction();
            var container = SubLevelContainer.getContainer(level);
            if (container != null) {
                var bounds = new BoundingBox3d(wa, wb).expand(.001);
                for (var hull : container.queryIntersecting(bounds)) {
                    if (hull == body || hull.isRemoved()) continue;
                    var pose = hull.logicalPose();
                    var from = pose.transformPositionInverse(wa);
                    var to = pose.transformPositionInverse(wb);
                    var hit = new LoadedRay(level, hull.getPlot(), from, to).hit();
                    if (hit != null) nearest = Math.min(nearest, hit.fraction());
                }
            }
            first *= nearest;
        }
        return new PlanetWeather.Column(sample, up, top - depth * first, top);
    }

    private static Biome.Precipitation earthBiome(Level level, PlanetAtlas atlas, Vector3d p, Direction up,
                                                   BlockPos anchor, Hit terrain) {
        var plot = atlas.body().getPlot();
        int base = Celestial.EARTH.width() / 2;
        int axis = up.getAxis().ordinal();
        var ground = terrain == null ? null : terrain.pos();
        // Never silently use the universe's the_void biome, or an all-air section's default
        // plains palette. The six-face generator wrote vanilla quart palettes into occupied sections.
        if (ground == null || Math.abs(ground.get(up.getAxis()) - anchor.get(up.getAxis())) > base + EarthTerrain.RELIEF) {
            var datum = new Vector3d(p).setComponent(axis, (base - 3) * up.getAxisDirection().getStep());
            ground = BlockPos.containing(anchor.getX() + .5 + datum.x, anchor.getY() + .5 + datum.y, anchor.getZ() + .5 + datum.z);
        }
        var chunk = plot.getChunk(plot.toLocal(new ChunkPos(ground)));
        if (chunk == null || chunk.isOutsideBuildHeight(ground)) return Biome.Precipitation.NONE;
        // Preserve vanilla's seeded choice at quart boundaries. If the winning neighbour isn't
        // in the loaded plot, fall back to the actual terrain cell, never a synthetic plains chunk.
        BlockPos cell = ground;
        var biome = level.getBiomeManager().withDifferentSource((qx, qy, qz) -> {
            var cp = new ChunkPos(QuartPos.toSection(qx), QuartPos.toSection(qz));
            var neighbour = cp.equals(chunk.getPos()) ? chunk : plot.getChunk(plot.toLocal(cp));
            return neighbour != null ? neighbour.getNoiseBiome(qx, qy, qz) : chunk.getNoiseBiome(
                    QuartPos.fromBlock(cell.getX()), QuartPos.fromBlock(cell.getY()), QuartPos.fromBlock(cell.getZ()));
        }).getBiome(cell).value();
        int x = (int)Math.floor(p.x + .5), y = (int)Math.floor(p.y + .5), z = (int)Math.floor(p.z + .5);
        return biome.getPrecipitationAt(EarthTerrain.climatePosition(up, x, y, z));
    }

    private record Hit(BlockPos pos, double fraction) {}

    /** Keep the current chunk while walking a ray; collision shapes use the actual local chunk,
     * not a world getter that can synchronously generate a neighbouring column. */
    private static final class LoadedRay {
        private final Level level;
        private final LevelPlot plot;
        private final Vec3 from, to;
        private final double length;
        private int lastX = Integer.MIN_VALUE, lastZ;
        private LevelChunk chunk;

        private LoadedRay(Level level, LevelPlot plot, Vec3 from, Vec3 to) {
            this.level = level;
            this.plot = plot;
            this.from = from;
            this.to = to;
            length = from.distanceTo(to);
        }

        private Hit hit() {
            return BlockGetter.traverseBlocks(from, to, this, LoadedRay::block, ray -> null);
        }

        private Hit block(BlockPos pos) {
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            if (lastX != x || lastZ != z) {
                lastX = x; lastZ = z;
                chunk = plot != null ? plot.getChunk(plot.toLocal(new ChunkPos(x, z))) : level.getChunkSource().getChunkNow(x, z);
            }
            if (chunk == null || chunk.isOutsideBuildHeight(pos)) return null;
            var state = chunk.getBlockState(pos);
            if (state.isAir()) return null;
            // Water blocks weather like vanilla's MOTION_BLOCKING heightmap. For dry blocks
            // use actual collision shapes, so glass is a roof but an open trapdoor need not be.
            var shape = !state.getFluidState().isEmpty() ? Shapes.block() : state.getCollisionShape(chunk, pos);
            if (shape.isEmpty()) return null;
            var hit = shape.clip(from, to, pos);
            return hit == null ? null : new Hit(pos.immutable(), Math.clamp(from.distanceTo(hit.getLocation()) / length, 0, 1));
        }
    }
}
