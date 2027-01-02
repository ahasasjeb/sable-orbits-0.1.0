package lvjia.nadir.imaging.scene;

import lvjia.nadir.satellite.SatelliteBlock;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.satellite.SolarTracking;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** One coordinate system, frozen exactly at the shutter. No chunk/level/block-entity reference survives. */
final class FrozenVolume implements BlockGetter, SurfaceFrame.View {
    private record Section(int x, int y, int z, PalettedContainer<BlockState> states) {}
    final SceneView.Pose pose;
    private final int minY, height;
    private final BlockPos kit;
    private final Quaterniond left, right;
    private final boolean orbitalEarth;
    private final BlockPos surfaceCenter;
    private final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<BlockAppearance> sampled = new Long2ObjectOpenHashMap<>();
    private final Long2ByteOpenHashMap sampledFluidLight = new Long2ByteOpenHashMap();
    private static final Quaterniond IDENTITY = new Quaterniond();
    private static final Vector3d ZERO = new Vector3d(), HINGE = new Vector3d(.5, SolarTracking.HEIGHT, .5);
    private static final BlockAppearance.Material WATER = new BlockAppearance.Material(0x3e79c7, .36f, false);
    private static final BlockAppearance.Material OCEAN = new BlockAppearance.Material(0x2457a3, 1, false);
    private static final BlockAppearance.Material LAVA = new BlockAppearance.Material(0xee7726, 1, true);
    private static final BlockAppearance.Material OTHER_FLUID = new BlockAppearance.Material(0x87b5ab, .6f, false);

    FrozenVolume(SceneView.Pose pose, int minY, int height, BlockPos kit, Quaterniond left, Quaterniond right,
                 boolean orbitalEarth, BlockPos surfaceCenter) {
        this.surfaceCenter = surfaceCenter;
        this.pose = pose;
        this.minY = minY;
        this.height = height;
        this.kit = kit;
        this.left = left;
        this.right = right;
        this.orbitalEarth = orbitalEarth;
    }
    @Override public SurfaceFrame sableOrbits$surfaceFrame(BlockPos pos) {
        return surfaceCenter == null ? SurfaceFrame.TOP : SurfaceFrame.at(surfaceCenter, pos);
    }
    private static final class Appearances {
        final java.util.EnumMap<SurfaceFrame, Map<BlockState, BlockAppearance>> byFrame = new java.util.EnumMap<>(SurfaceFrame.class);
        // These states have no offset, shutter-dependent data, or orientation on this volume.
        // Keep TOP-oriented slabs/plants in byFrame, never in this position-independent map.
        final Map<BlockState, BlockAppearance> invariant = new IdentityHashMap<>();
        Map<BlockState, BlockAppearance> forFrame(SurfaceFrame f) {
            return byFrame.computeIfAbsent(f, face -> new IdentityHashMap<>());
        }
    }
    boolean empty() { return sections.isEmpty(); }
    // Vanilla water/lava use uniform FluidType light levels. Other fluids may
    // override the level-aware NeoForge API, so capture those values on the
    // shutter thread too. This avoids revisiting every vanilla water block.
    private static boolean needsFluidSample(FluidState fluid) {
        var type = fluid.getType();
        return !fluid.isEmpty() && type != Fluids.WATER && type != Fluids.FLOWING_WATER
                && type != Fluids.LAVA && type != Fluids.FLOWING_LAVA;
    }

    void capture(LevelChunk chunk, SceneView view, BlockAndTintGetter loaded, SceneCapture.Budget budget) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        var live = chunk.getSections();
        for (int i = 0; i < live.length; i++) {
            var section = live[i];
            if (section.hasOnlyAir() || !section.maybeHas(BlockAppearance::potentiallyVisible)) continue;
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            // One-block halo for partial/dynamic models extending into adjacent cells.
            if (!view.visible(pose.world(x0 + 8, y0 + 8, z0 + 8), 16 * pose.largestScale)) continue;
            var states = section.getStates();
            // PalettedContainer.copy deep-copies both the palette and its packed bit storage.
            // The allowance also covers hash palettes, map entries, and section headers.
            budget.add(1024L + 4L * states.getSerializedSize());
            sections.put(SectionPos.asLong(x0 >> 4, y0 >> 4, z0 >> 4),
                    new Section(x0, y0, z0, states.copy()));
            if (!section.maybeHas(state -> BlockAppearance.needsShutterSample(state)
                    || needsFluidSample(state.getFluidState()))) continue;
            var pos = new BlockPos.MutableBlockPos();
            for (int j = 0; j < 4096; j++) {
                int x = j & 15, y = j >> 8, z = j >> 4 & 15;
                var state = states.get(x,y,z);
                boolean shape = BlockAppearance.needsShutterSample(state);
                var fluid = state.getFluidState();
                boolean fluidLight = needsFluidSample(fluid);
                if (!shape && !fluidLight) continue;
                pos.set(x0 + x, y0 + y, z0 + z);
                if (shape) {
                    var appearance = BlockAppearance.sample(state, loaded, pos);
                    budget.add(256L + 96L * appearance.boxes().size());
                    sampled.put(pos.asLong(), appearance);
                }
                if (fluidLight) {
                    int emission = fluid.getFluidType().getLightLevel(fluid, loaded, pos);
                    budget.add(48);
                    sampledFluidLight.put(pos.asLong(), (byte) Math.clamp(emission, 0, 15));
                }
            }
        }
    }
    @Override public int getHeight() { return height; }
    @Override public int getMinBuildHeight() { return minY; }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockState getBlockState(BlockPos pos) { return state(pos.getX(), pos.getY(), pos.getZ()); }
    private BlockState state(int x, int y, int z) {
        var s = sections.get(SectionPos.asLong(x >> 4, y >> 4, z >> 4));
        return s == null ? Blocks.AIR.defaultBlockState() : s.states.get(x & 15, y & 15, z & 15);
    }

    static boolean inSection(int x, int y, int z) {
        return ((x | y | z) & ~15) == 0;
    }

    private BlockAppearance appearance(BlockState state, BlockPos pos, Appearances cache) {
        var known = cache.invariant.get(state);
        if (known != null) return known;
        if (BlockAppearance.needsShutterSample(state)) {
            var s = sampled.get(pos.asLong());
            return s == null ? BlockAppearance.NONE : s;
        }
        if (state.hasOffsetFunction()) return BlockAppearance.sample(state, this, pos);
        var byState = cache.invariant;
        if (surfaceCenter != null && SurfaceBlocks.upright(state)) {
            byState = cache.forFrame(sableOrbits$surfaceFrame(pos));
            known = byState.get(state);
            if (known != null) return known;
        }
        var value = BlockAppearance.sample(state, this, pos);
        byState.put(state, value);
        return value;
    }
    private float fluidHeight(FluidState fluid, BlockPos pos) {
        return fluid.getType().isSame(state(pos.getX(), pos.getY() + 1, pos.getZ()).getFluidState().getType())
                ? 1 : fluid.getOwnHeight();
    }
    private boolean hardware(BlockState state) {
        return SatelliteBlock.isCore(state) || SatelliteBlock.isWing(state);
    }
    private void hardware(BlockState state, BlockPos pos, List<CameraFrame.Cube> out, float thermal) {
        var origin = new Vector3d(pos.getX(), pos.getY(), pos.getZ());
        if (SatelliteBlock.isCore(state)) {
            CameraHardware.emit(CameraHardware.CORE, pose, origin, IDENTITY, ZERO, out, thermal);
        } else {
            CameraHardware.emit(CameraHardware.MOUNT, pose, origin, IDENTITY, ZERO, out, thermal);
            if (kit != null && pos.getY() == kit.getY() && pos.getZ() == kit.getZ()) {
                int wing = pos.getX() - kit.getX();
                if (wing == -1 || wing == 1)
                    CameraHardware.emit(CameraHardware.WING, pose, origin, wing < 0 ? left : right, HINGE, out, thermal);
            }
        }
    }

    void mesh(List<CameraFrame.Cube> out, CameraFrame.Band band, Vector3d eye) {
        boolean infrared = band == CameraFrame.Band.INFRARED;
        var cache = new Appearances();
        var tiles = new java.util.HashMap<SectionFaces.Tile,SectionFaces.Tile>();
        var planar = new SectionFaces();
        var pos = new BlockPos.MutableBlockPos();
        var neighbor = new BlockPos.MutableBlockPos();
        // A lens embedded in solid material can see exit faces. From outside,
        // discard opaque back faces before they consume the scene mesh budget.
        boolean outside = getBlockState(BlockPos.containing(eye.x, eye.y, eye.z)).isAir();
        for (var s : sections.values()) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Camera stopped");
            for (int j = 0; j < 4096; j++) {
                int x = j & 15, y = j >> 8, z = j >> 4 & 15;
                var state = s.states.get(x,y,z);
                if (!BlockAppearance.potentiallyVisible(state)) continue;
                pos.set(s.x + x, s.y + y, s.z + z);
                var fluid = state.getFluidState();
                boolean kitPart = hardware(state);
                var actual = appearance(state, pos, cache);
                if (kitPart) hardware(state, pos, out, infrared ? actual.material().thermal() : 0);
                var look = kitPart ? BlockAppearance.NONE : actual;
                if (look == BlockAppearance.NONE && fluid.isEmpty()) continue;
                // Far-side vegetation, buildings and water also count towards
                // the geometry budget. Allow for shapes overhanging their cell.
                if (orbitalEarth && !look.full() && outside && covered(pos, eye, neighbor, cache, 1)) continue;
                // Waterlogged stairs and fences carry both solid and fluid faces.
                boolean hasFluid = !look.full() && !fluid.isEmpty();
                float height = hasFluid ? fluidHeight(fluid, pos) : 0;
                var mat = hasFluid ? fluidMaterial(fluid, pos, infrared) : null;
                // At orbital scale each full sea cell represents 100 km of water.
                // A translucent surface alone would show stars through the planet.
                if (orbitalEarth && band == CameraFrame.Band.OPTICAL && mat == WATER && fluid.isSource()) {
                    mat = OCEAN;
                    height = 1;
                }
                int exposed = 0;
                for (int face = 0; face < 6; face++) {
                    int nx = x + SectionFaces.DX[face], ny = y + SectionFaces.DY[face], nz = z + SectionFaces.DZ[face];
                    neighbor.set(s.x + nx, s.y + ny, s.z + nz);
                    // Bypass the section map only for a neighbour in this frozen palette.
                    // Keep absolute coordinates for dynamic appearance and fluid queries.
                    var other = inSection(nx, ny, nz) ? s.states.get(nx, ny, nz) : getBlockState(neighbor);
                    var next = hardware(other) ? BlockAppearance.NONE : appearance(other, neighbor, cache);
                    boolean opaque = next.full() && next.material().opacity() == 1;
                    if (!opaque && !(look.full() && next.full() && state == other)) exposed |= 1 << face;
                    if (!opaque && height > 0) {
                        var adjacent = other.getFluidState();
                        boolean same = fluid.getType().isSame(adjacent.getType());
                        if (!same) {
                            putTile(planar, tiles, face, x, y, z, new SectionFaces.Tile(mat, height));
                        } else if (face < 4 && (height == 1 || adjacent.getOwnHeight() < height)) {
                            if (mat == OCEAN && adjacent.isSource()) continue;
                            var side = SectionFaces.Tile.fluidSide(mat, height, fluidHeight(adjacent, neighbor));
                            if (side != null) putTile(planar, tiles, face, x, y, z, side);
                        }
                    }
                }
                // Do not let different thermal values split non-IR surfaces into
                // different greedy rectangles and perturb their lighting/occlusion.
                int nozzle = infrared ? look.nozzleMask() : 0;
                var normal = infrared ? look.material() : look.material().withThermal(0);
                if (look.full()) {
                    if (outside && exposed != 0 && normal.opacity() == 1) exposed &= facingEye(pos, eye);
                    if (exposed == 0 || (outside && covered(pos, eye, neighbor, cache, 0))) continue;
                    if (band == CameraFrame.Band.OPTICAL && normal.luminous()) normal = look.opticalSurface(state, pos);
                    tile(planar, tiles, exposed & ~nozzle, x, y, z, normal, 1);
                    tile(planar, tiles, exposed & nozzle, x, y, z, look.nozzleMaterial(), 1);
                } else {
                    for (var b : look.boxes()) {
                        int mask = exposed | interior(b);
                        emitBlockBox(out, pos, b, mask & ~nozzle, normal);
                        emitBlockBox(out, pos, b, mask & nozzle, look.nozzleMaterial());
                    }
                }
            }
            planar.flush(s.x, s.y, s.z, pose, out);
        }
    }

    static int facingEye(BlockPos pos, Vector3d eye) {
        double x = eye.x - pos.getX(), y = eye.y - pos.getY(), z = eye.z - pos.getZ();
        int mask = z > 1 ? 1 : z < 0 ? 4 : 0;
        mask |= x > 1 ? 2 : x < 0 ? 8 : 0;
        mask |= y > 1 ? 16 : y < 0 ? 32 : 0;
        return mask;
    }

    // Test the entire bundle of rays from a cell to the pupil. For distant
    // planetary shots, test in plot units. A quarter of the way to the lens
    // can be well outside the planet even for cells on the far hemisphere.
    private boolean covered(BlockPos pos, Vector3d eye, BlockPos.MutableBlockPos at,
                            Appearances cache, double margin) {
        if (!orbitalEarth) return blocked(pos, eye, at, cache, .25, margin);
        double distance = eye.distance(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        for (int step = 8; step <= 128 && step < distance; step *= 2) {
            if (blocked(pos, eye, at, cache, step / distance, margin)) return true;
        }
        return false;
    }

    private boolean blocked(BlockPos pos, Vector3d eye, BlockPos.MutableBlockPos at,
                            Appearances cache, double t, double margin) {
        double x = (1 - t) * (pos.getX() - margin) + t * eye.x;
        double y = (1 - t) * (pos.getY() - margin) + t * eye.y;
        double z = (1 - t) * (pos.getZ() - margin) + t * eye.z;
        double side = (1 - t) * (1 + 2 * margin);
        for (int py = (int) Math.floor(y); py <= y + side; py++) {
            for (int pz = (int) Math.floor(z); pz <= z + side; pz++) {
                for (int px = (int) Math.floor(x); px <= x + side; px++) {
                    var state = state(px, py, pz);
                    if (state.isAir() || hardware(state)) return false;
                    var block = appearance(state, at.set(px, py, pz), cache);
                    if (!block.full() || block.material().opacity() < 1) return false;
                }
            }
        }
        return true;
    }

    private BlockAppearance.Material fluidMaterial(FluidState fluid, BlockPos pos, boolean infrared) {
        var material = fluid.is(FluidTags.WATER) ? WATER : fluid.is(FluidTags.LAVA) ? LAVA : OTHER_FLUID;
        if (!infrared) return material.withThermal(0);
        // Only the static vanilla FluidType values are queried here; modded
        // level-aware light was frozen before the worker received the snapshot.
        int emission = needsFluidSample(fluid) ? sampledFluidLight.get(pos.asLong())
                : fluid.getFluidType().getLightLevel();
        return material.withThermal(BlockAppearance.fromLight(emission));
    }

    private void emitBlockBox(List<CameraFrame.Cube> out, BlockPos pos, AABB b, int mask,
                              BlockAppearance.Material m) {
        if (mask == 0) return;
        out.add(new CameraFrame.Cube(pose.world(pos.getX() + (b.minX + b.maxX) * .5,
                        pos.getY() + (b.minY + b.maxY) * .5, pos.getZ() + (b.minZ + b.maxZ) * .5),
                pose.rotation, pose.half(b.getXsize() * .5, b.getYsize() * .5, b.getZsize() * .5),
                -1, m.color(), m.luminous(), m.opacity(), mask, m.thermal()));
    }

    private static int interior(AABB box) {
        return (box.maxZ < 1 ? 1 : 0) | (box.maxX < 1 ? 2 : 0) | (box.minZ > 0 ? 4 : 0)
                | (box.minX > 0 ? 8 : 0) | (box.maxY < 1 ? 16 : 0) | (box.minY > 0 ? 32 : 0);
    }
    private static void tile(SectionFaces planar, Map<SectionFaces.Tile,SectionFaces.Tile> tiles,
                             int mask, int x, int y, int z, BlockAppearance.Material material, float height) {
        if (mask == 0) return;
        var key = new SectionFaces.Tile(material, height);
        var tile = tiles.computeIfAbsent(key, k -> k);
        for (int f = 0; f < 6; f++) if ((mask & 1 << f) != 0) planar.put(f,x,y,z,tile);
    }
    private static void putTile(SectionFaces planar, Map<SectionFaces.Tile,SectionFaces.Tile> tiles,
                                int face, int x, int y, int z, SectionFaces.Tile key) {
        planar.put(face, x, y, z, tiles.computeIfAbsent(key, k -> k));
    }
}
