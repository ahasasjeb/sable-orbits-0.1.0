package lvjia.nadir.imaging.scene;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.mixin.CameraChunkAccess;
import lvjia.nadir.satellite.SolarTracking;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.Fragments;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Shutter on the main thread; expand only these copies on the server's serial rendering worker. */
public final class SceneCapture {
    // A tiny compressed section can expand into thousands of disconnected independently shaped
    // blocks. Bound this separate working set too, with a visible failure rather than a partial image.
    private static final int MAX_PRIMITIVES = 100_000;
    static final class Budget {
        private final long limit;
        long used;
        Budget(long limit) { this.limit = limit; add(2048); }
        void add(long bytes) {
            if (bytes < 0 || bytes > limit - used)
                throw new IllegalArgumentException("Camera exposure snapshot memory budget exceeded");
            used += bytes;
        }
    }
    private final SceneView view;
    private final List<CameraFrame.Cube> fixed;
    private final List<FrozenVolume> volumes;
    private final List<Rock> rocks;
    private final long bytes;
    private final SceneLighting lighting;

    private record Rock(List<Fragments.Piece> shape, long mask, Vector3d anchor, Quaterniond rotation, double scale) {}
    private SceneCapture(SceneView view, List<CameraFrame.Cube> fixed, List<FrozenVolume> volumes,
                        List<Rock> rocks, long bytes, SceneLighting lighting) {
        this.view = view;
        this.fixed = List.copyOf(fixed);
        this.volumes = List.copyOf(volumes);
        this.rocks = List.copyOf(rocks);
        this.bytes = bytes;
        this.lighting = lighting;
    }
    public long estimatedBytes() { return bytes; }
    public CameraFrame.Background background() { return lighting.background(); }
    public Vector3d light() { return new Vector3d(lighting.light()); }

    public static SceneCapture capture(SolarSystem solar, ServerSubLevelContainer container, ServerSubLevel camera,
                                       Vector3d eye, Quaterniond rotation, int width, int height,
                                       double fovDegrees, long maxBytes) {
        if (camera.isRemoved()) throw new IllegalArgumentException("Camera no longer exists");
        return capture(container.getLevel(), solar, container, eye, rotation, width, height, fovDegrees, maxBytes);
    }

    /** Both standalone devices and the original satellites use the same shutter and mesh. */
    public static SceneCapture capture(ServerLevel level, SolarSystem solar, ServerSubLevelContainer container,
                                       Vector3d eye, Quaterniond rotation, int width, int height,
                                       double fovDegrees, long maxBytes) {
        return capture(level, solar, container, eye, rotation, width, height, fovDegrees, maxBytes, true);
    }

    public static SceneCapture capture(ServerLevel level, SolarSystem solar, ServerSubLevelContainer container,
                                       Vector3d eye, Quaterniond rotation, int width, int height,
                                       double fovDegrees, long maxBytes, boolean opticalBand) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Shutter must run on server thread");
        if (!Nadir.isSpace(level)) solar = null; // Never materialise or inspect an orbital system here.
        var view = new SceneView(eye, rotation, width, height, fovDegrees);
        var budget = new Budget(maxBytes);
        var fixed = new ArrayList<CameraFrame.Cube>();
        var volumes = new ArrayList<FrozenVolume>();
        var rocks = new ArrayList<Rock>();
        var loaded = new LoadedOnly(level, container);
        var worldPose = new SceneView.Pose(null);
        if (solar != null) {
            worldPose.position.y = OrbitalSpace.offset(level, eye.y);
        }
        boolean planetary = PlanetaryWorld.isSurface(level);
        var parent = new FrozenVolume(worldPose, level.getMinBuildHeight(), level.getHeight(), null, null, null, false, null);
        // getChunks() only exposes the current visible holder map. Never invoke getChunk(), add
        // tickets, join a chunk future, or render Sable's storage coordinates as real-space blocks.
        var holders = ((CameraChunkAccess) level.getChunkSource().chunkMap).sableOrbits$cameraChunks();
        for (var h : holders) {
            if (container != null && container.inBounds(h.getPos())) continue;
            if (planetary && (solar != null) != PlanetaryWorld.inOrbit(level,
                    h.getPos().getMiddleBlockX(), h.getPos().getMiddleBlockZ())) continue;
            var chunk = h.getFullChunkFuture().getNow(ChunkHolder.UNLOADED_LEVEL_CHUNK).orElse(null);
            if (chunk != null) parent.capture(chunk, view, loaded, budget);
        }
        if (!parent.empty()) volumes.add(parent);
        var sun = solar == null || container == null ? null : solar.sun(container);
        var sunlight = sun == null || sun.getMassTracker().isInvalid() ? null : Nadir.center(sun);
        var lighting = SceneLighting.capture(level, container, eye, sunlight, solar != null);
        SurfaceExposure surface = null;
        Map<ServerSubLevel,SceneView.Pose> poses = new IdentityHashMap<>();
        for (var body : container == null ? List.<ServerSubLevel>of() : container.getAllSubLevels()) {
            if (body.isRemoved()) continue;
            if (planetary && (solar != null) != OrbitalSpace.active(body)) continue;
            var pose = new SceneView.Pose(body.logicalPose());
            if (solar != null) OrbitalSpace.global(body, pose.position);
            poses.put(body, pose);
            var type = solar == null ? null : solar.typeOf(body);
            if (!planetary && type != null && type.namedAsteroid()) {
                if (view.visible(pose.position, type.diameter())) {
                    budget.add(256);
                    var shape = Fragments.shape(type, body.getUniqueId());
                    rocks.add(new Rock(shape, Fragments.fullMask(shape.size()), pose.position, pose.rotation,
                            Fragments.modelScale(type, shape)));
                }
                continue;
            }
            if (type != null && type.side > 0) {
                var center = Celestial.center(body, body.logicalPose());
                double side = planetary ? type.width() : type.side;
                double distance = eye.distance(center);
                if (planetary && opticalBand && sunlight != null)
                    surface = SurfaceExposure.nearer(level, surface, body, type, pose, center, eye);
                double optical = type.opticalWidth(side, distance);
                if (type == Celestial.SUN) {
                    budget.add(448);
                    PlanetOptics.corona(view, center, optical, distance, fixed);
                }
                if ((!planetary || optical > side) && !Atmosphere.giant(type)) {
                    var half = pose.half(optical * .5, optical * .5, optical * .5);
                    if (view.visible(center, half.length())) {
                        budget.add(384);
                        fixed.add(new CameraFrame.Cube(center, pose.rotation, half, type.textureIndex(), 0, type == Celestial.SUN));
                    }
                    if (planetary) continue;
                }
                if (sunlight != null && Atmosphere.hazeHeight(type, planetary) > 0) {
                    int start = fixed.size();
                    PlanetOptics.atmosphere(view, pose, type, planetary, eye, center, sunlight, level.getGameTime(),
                            planetary && opticalBand ? level.getThunderLevel(1) : 0, fixed);
                    budget.add(512L * (fixed.size() - start));
                }
            }
            var kit = type == Celestial.SATELLITE ? body.getPlot().getCenterBlock() : null;
            Quaterniond left = null, right = null;
            if (kit != null) {
                var craft = solar.users.craft.get(body.getUniqueId());
                var panels = craft == null ? null : craft.panels();
                var center = Celestial.center(body, body.logicalPose());
                left = panels != null ? panels.wing(-1).rotation() : new Quaterniond(SolarTracking.orientation(
                        sunlight, center, new Quaternionf(pose.rotation), -1));
                right = panels != null ? panels.wing(1).rotation() : new Quaterniond(SolarTracking.orientation(
                        sunlight, center, new Quaternionf(pose.rotation), 1));
            }
            boolean orbitalEarth = planetary && type == Celestial.EARTH
                    && eye.distanceSquared(Celestial.center(body, body.logicalPose())) > .75 * type.width() * type.width();
            // Freeze only the immutable plot-space center, never a Level/body on the CPU worker.
            var anchor = body.getPlot().getCenterBlock();
            var volume = new FrozenVolume(pose, level.getMinBuildHeight(), level.getHeight(), kit, left, right, orbitalEarth,
                    planetary && lvjia.nadir.world.PlanetAtlas.frame(level, anchor) != null ? anchor.immutable() : null);
            for (var holder : body.getPlot().getLoadedChunks()) volume.capture(holder.getChunk(), view, loaded, budget);
            if (!volume.empty()) { budget.add(1024); volumes.add(volume); }
        }
        for (var entity : level.getAllEntities()) {
            if (entity.isRemoved() || entity.isInvisible() || entity.isSpectator() || entity.getType() == EntityType.MARKER
                    || entity.getType() == EntityType.INTERACTION || entity.getType() == EntityType.AREA_EFFECT_CLOUD)
                continue; // particles/interaction markers are not solid models
            var p = entity.chunkPosition();
            boolean storage = container != null && container.inBounds(p);
            if (!storage && planetary && (solar != null) != PlanetaryWorld.inOrbit(entity)) continue;
            var plot = storage ? container.getPlot(p) : null;
            if (storage && plot == null) continue;
            // A player standing on a ship often already has world-space coordinates. Only convert
            // entities actually stored in a plot, not entities merely tracking that sublevel.
            var pose = plot == null ? worldPose : poses.get(plot.getSubLevel());
            if (pose == null) continue;
            var box = entity.getBoundingBox();
            // Some visual-only entities have no hitbox but an explicit render bound.
            if (!(box.getXsize() > 0 && box.getYsize() > 0 && box.getZsize() > 0))
                box = entity.getBoundingBoxForCulling();
            if (!(box.getXsize() > 0 && box.getYsize() > 0 && box.getZsize() > 0)) continue;
            var c = box.getCenter();
            var center = pose.world(c.x, c.y, c.z);
            if (solar != null && !storage) {
                center.y = c.y + OrbitalSpace.offset(entity);
            }
            var half = pose.half(box.getXsize() * .5, box.getYsize() * .5, box.getZsize() * .5);
            if (!view.visible(center, half.length())) continue;
            budget.add(384);
            fixed.add(new CameraFrame.Cube(center, pose.rotation, half, -1, entityColor(entity), false));
        }
        if (solar != null) for (var rock : solar.dormant()) {
            if (rock.pieces() == 0) continue;
            var anchor = rock.anchor(new Vector3d());
            if (!view.visible(anchor, Fragments.MAX_RADIUS)) continue;
            budget.add(256);
            rocks.add(new Rock(Fragments.shape(rock.type(), rock.id()), rock.pieces(), anchor,
                    new Quaterniond(rock.rotation()).normalize(), 1));
        }
        if (surface != null) lighting = surface.capture(level, view, eye, lighting, fixed, budget);
        return new SceneCapture(view, fixed, volumes, rocks, budget.used, lighting);
    }
    private static int entityColor(Entity entity) {
        BlockState state = entity instanceof FallingBlockEntity f ? f.getBlockState()
                : entity instanceof ItemEntity i && i.getItem().getItem() instanceof BlockItem b
                ? b.getBlock().defaultBlockState() : null;
        if (state != null) {
            int c = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
            if (c != 0) return c;
        }
        return entity instanceof ItemEntity ? 0xd2c29a : entity instanceof Player ? 0x779fa8
                : entity instanceof Boat ? 0xa17b51 : entity instanceof LivingEntity ? 0x967e69 : 0xb9bab5;
    }
    public List<CameraFrame.Cube> geometry(CameraFrame.Band band) {
        var result = new ArrayList<CameraFrame.Cube>() {
            @Override public boolean add(CameraFrame.Cube cube) {
                if (size() >= MAX_PRIMITIVES) throw new IllegalArgumentException("Camera scene geometry budget exceeded");
                return super.add(cube);
            }
        };
        for (var c : fixed) result.add(c);
        for (var volume : volumes) volume.mesh(result, band, view.localEye(volume.pose));
        var materials = new IdentityHashMap<Block,BlockAppearance>();
        for (var rock : rocks) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Camera stopped");
            for (long bits = rock.mask; bits != 0; bits &= bits - 1) {
                int i = Long.numberOfTrailingZeros(bits);
                if (i >= rock.shape.size()) break;
                var p = rock.shape.get(i);
                var off = p.offset();
                var center = rock.rotation.transform(new Vector3d(off.getX(), off.getY(), off.getZ())).mul(rock.scale).add(rock.anchor);
                if (!view.visible(center, Math.sqrt(.75) * rock.scale)) continue;
                var look = materials.computeIfAbsent(p.block(), block ->
                        BlockAppearance.sample(block.defaultBlockState(), EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                var m = look.material();
                result.add(new CameraFrame.Cube(center, rock.rotation, new Vector3d(.5 * rock.scale), -1, m.color(), false,
                        m.opacity(), CameraFrame.ALL_FACES, m.thermal()));
            }
        }
        return result;
    }

    /** Dynamic shapes may query neighbours and block entities. This view only touches loaded data. */
    private record LoadedOnly(ServerLevel level, ServerSubLevelContainer container) implements BlockAndTintGetter, lvjia.nadir.world.SurfaceFrame.View {
        @Override public lvjia.nadir.world.SurfaceFrame sableOrbits$surfaceFrame(BlockPos pos) {
            return lvjia.nadir.world.SurfaceFrame.at(level, pos);
        }
        private LevelChunk chunk(BlockPos pos) {
            var p = new ChunkPos(pos);
            return container != null && container.inBounds(p) ? container.getChunk(p) : level.getChunkSource().getChunkNow(p.x, p.z);
        }
        @Override public float getShade(Direction face, boolean shade) { return level.getShade(face, shade); }
        @Override public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
        @Override public int getBlockTint(BlockPos pos, ColorResolver color) {
            var c = chunk(pos);
            if (c == null) return 0xffffff;
            int y = Math.clamp(pos.getY(), level.getMinBuildHeight(), level.getMaxBuildHeight()-1);
            var biome = c.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(y),
                    QuartPos.fromBlock(pos.getZ())).value();
            return color.getColor(biome, pos.getX(), pos.getZ());
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) {
            var c = chunk(pos);
            return c == null ? null : c.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        }
        @Override public BlockState getBlockState(BlockPos pos) {
            var c = chunk(pos);
            return c == null ? Blocks.AIR.defaultBlockState() : c.getBlockState(pos);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    }
}
