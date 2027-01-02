package lvjia.nadir.world.tree;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.*;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.*;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.HugeMushroomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.*;
import net.minecraft.world.ticks.*;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.*;

/**
 * Coordinate chart for a vanilla tree or giant mushroom, rooted at its small plant. Native
 * trunk/foliage placers and decorators see their normal +Y world, including
 * actual obstacles, fluids and pending edits. The live plot sees no writes
 * until the feature succeeds. Never provide a raw chunk, live block entity
 * or server level to a decorator in this chart.
 */
public final class SurfaceTree implements WorldGenLevel {
    private static final java.util.Set<Class<? extends RuntimeException>> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final int REACH = 128, MAX_EDITS = 32_768;
    private final ServerLevel level;
    private final dev.ryanhcode.sable.sublevel.SubLevel plot;
    private long tickOrder;
    private final BlockPos root;
    private final SurfaceFrame frame;
    private final RandomSource random;
    private final Map<BlockPos, Edit> edits = new LinkedHashMap<>();
    private final Map<BlockPos, BlockEntity> entities = new HashMap<>();
    private final List<Runnable> ticks = new ArrayList<>();
    private record Edit(BlockState state, int flags, int depth) {}
    private static final class OutsideChart extends RuntimeException {
        private OutsideChart() { super(null, null, false, false); }
    }

    private SurfaceTree(ServerLevel level, BlockPos root, SurfaceFrame frame, RandomSource random) {
        this.level = level;
        this.root = root.immutable();
        this.frame = frame;
        this.random = random;
        plot = Sable.HELPER.getContaining(level, root);
    }

    /** Preserve another mod's tree contract; a custom tree part may require a
     * real WorldGenRegion/ServerLevel. Ordinary JSON combinations of vanilla
     * placers and decorators still use the original feature in the chart. */
    public static boolean supports(ConfiguredFeature<?,?> feature) {
        if (feature.feature() != Feature.TREE || !(feature.config() instanceof TreeConfiguration tree)) return false;
        return vanilla(tree.trunkPlacer) && vanilla(tree.foliagePlacer) && vanilla(tree.minimumSize)
                && vanilla(tree.trunkProvider) && vanilla(tree.dirtProvider) && vanilla(tree.foliageProvider)
                && tree.rootPlacer.map(SurfaceTree::vanilla).orElse(true)
                && tree.decorators.stream().allMatch(SurfaceTree::vanilla);
    }

    /** The stock mushroom features use fixed state providers; do not reinterpret a custom
     * noise provider’s absolute coordinates or a replacement feature from the grow event. */
    public static boolean supportsMushroom(ConfiguredFeature<?,?> feature) {
        return (feature.feature() == Feature.HUGE_BROWN_MUSHROOM || feature.feature() == Feature.HUGE_RED_MUSHROOM)
                && feature.config() instanceof HugeMushroomFeatureConfiguration fungus
                && fungus.capProvider.getClass() == SimpleStateProvider.class
                && fungus.stemProvider.getClass() == SimpleStateProvider.class;
    }

    private static boolean vanilla(Object part) {
        return part.getClass().getModule() == Feature.class.getModule()
                && part.getClass().getPackageName().startsWith("net.minecraft.world.level.levelgen.");
    }

    public static boolean grow(ServerLevel level, BlockPos origin, SurfaceFrame frame, RandomSource random,
                               Predicate<WorldGenLevel> feature) {
        var chart = new SurfaceTree(level,origin,frame,random);
        if (chart.plot == null) return false;
        try {
            if (!feature.test(chart)) return false;
        } catch (OutsideChart unsupported) {
            // Custom tree parts asking for an unmappable world column or a raw
            // Level cannot safely be rotated. TreeGrower restores the sapling.
            return false;
        } catch (RuntimeException incompatibleNeighbour) {
            // Neighbour shape callbacks (including other mods) also run inside
            // the feature. Its real sapling was removed by TreeGrower, which
            // restores it only on ordinary false. No chart edits reached the plot.
            if (WARNED.add(incompatibleNeighbour.getClass())) {
                com.mojang.logging.LogUtils.getLogger().warn("Cannot grow plant in its surface chart; original plant retained",incompatibleNeighbour);
            }
            return false;
        }
        chart.commit();
        return true;
    }

    private BlockPos physical(BlockPos p) { return frame.offset(root,p.getX(),p.getY(),p.getZ()); }
    private boolean contains(BlockPos p) {
        if (p.getX() < -REACH || p.getX() > REACH || p.getY() < -REACH || p.getY() > REACH
                || p.getZ() < -REACH || p.getZ() > REACH) return false;
        var q = physical(p);
        return !level.isOutsideBuildHeight(q) && Sable.HELPER.getContaining(level,q) == plot;
    }

    @Override public boolean ensureCanWrite(BlockPos p) { return contains(p); }
    @Override public BlockState getBlockState(BlockPos p) {
        var edit = edits.get(p);
        if (edit != null) return edit.state;
        return contains(p) ? SurfaceBlocks.unfold(level.getBlockState(physical(p)),frame) : Blocks.BARRIER.defaultBlockState();
    }
    @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
    @Override public boolean isStateAtPosition(BlockPos p, Predicate<BlockState> match) { return match.test(getBlockState(p)); }
    @Override public boolean isFluidAtPosition(BlockPos p, Predicate<FluidState> match) { return match.test(getFluidState(p)); }
    @Override public boolean setBlock(BlockPos p, BlockState state, int flags, int depth) {
        if (!contains(p) || edits.size() >= MAX_EDITS) throw new OutsideChart();
        var key = p.immutable();
        var old = edits.put(key, new Edit(state, flags, depth));
        if (old == null || old.state.getBlock() != state.getBlock()) entities.remove(key);
        return true;
    }
    @Override public boolean removeBlock(BlockPos p, boolean moving) {
        return setBlock(p,getFluidState(p).createLegacyBlock(),moving ? 67 : 3);
    }

    @Override public @Nullable BlockEntity getBlockEntity(BlockPos p) {
        var edit = edits.get(p);
        if (edit == null || !(edit.state.getBlock() instanceof EntityBlock owner)) return null;
        // A new nest in this very tree can receive its vanilla bee occupants.
        // No access to pre-existing BEs/inventories through a virtual reader.
        return entities.computeIfAbsent(p.immutable(), k -> owner.newBlockEntity(k, edit.state));
    }

    private void commit() {
        for (var entry : edits.entrySet()) {
            var edit = entry.getValue();
            level.setBlock(physical(entry.getKey()), SurfaceBlocks.fold(edit.state,frame), edit.flags,edit.depth);
        }
        entities.forEach((p, data) -> {
            var live = level.getBlockEntity(physical(p));
            if (live != null && live.getType() == data.getType()) {
                live.loadWithComponents(data.saveWithoutMetadata(level.registryAccess()), level.registryAccess());
                live.setChanged();
            }
        });
        ticks.forEach(Runnable::run);
    }

    private <T> LevelTickAccess<T> scheduled(LevelTickAccess<T> real) {
        return new LevelTickAccess<>() {
            public void schedule(ScheduledTick<T> tick) {
                if (!contains(tick.pos()) || ticks.size() >= MAX_EDITS) throw new OutsideChart();
                var pos = physical(tick.pos());
                ticks.add(() -> real.schedule(new ScheduledTick<>(tick.type(), pos, tick.triggerTick(),
                        tick.priority(), level.nextSubTickCount())));
            }
            public boolean hasScheduledTick(BlockPos p,T type) { return real.hasScheduledTick(physical(p),type); }
            public boolean willTickThisTick(BlockPos p,T type) { return real.willTickThisTick(physical(p),type); }
            public int count() { return real.count(); }
        };
    }
    @Override public LevelTickAccess<Block> getBlockTicks() { return scheduled(level.getBlockTicks()); }
    @Override public LevelTickAccess<Fluid> getFluidTicks() { return scheduled(level.getFluidTicks()); }
    @Override public void scheduleTick(BlockPos p,Block block,int delay) { scheduleTick(p,block,delay,TickPriority.NORMAL); }
    @Override public void scheduleTick(BlockPos p,Block block,int delay,TickPriority priority) {
        getBlockTicks().schedule(new ScheduledTick<>(block,p,level.getGameTime()+delay,priority,nextSubTickCount()));
    }
    @Override public void scheduleTick(BlockPos p,Fluid fluid,int delay) { scheduleTick(p,fluid,delay,TickPriority.NORMAL); }
    @Override public void scheduleTick(BlockPos p,Fluid fluid,int delay,TickPriority priority) {
        getFluidTicks().schedule(new ScheduledTick<>(fluid,p,level.getGameTime()+delay,priority,nextSubTickCount()));
    }
    @Override public long nextSubTickCount() { return tickOrder++; }
    @Override public long dayTime() { return level.dayTime(); }
    @Override public long getSeed() { return level.getSeed(); }
    @Override public RandomSource getRandom() { return random; }
    @Override public boolean isClientSide() { return false; }
    @Override public int getMinBuildHeight() { return -REACH; }
    @Override public int getHeight() { return 2 * REACH + 1; }
    @Override public int getSkyDarken() { return level.getSkyDarken(); }
    @Override public int getRawBrightness(BlockPos p,int darken) { return level.getRawBrightness(physical(p),darken); }
    @Override public int getBrightness(LightLayer layer,BlockPos p) { return level.getBrightness(layer,physical(p)); }
    @Override public float getShade(Direction side,boolean shade) { return level.getShade(frame.toPlot(side),shade); }
    @Override public int getBlockTint(BlockPos p,ColorResolver resolver) { return level.getBlockTint(physical(p),resolver); }
    @Override public DifficultyInstance getCurrentDifficultyAt(BlockPos p) { return level.getCurrentDifficultyAt(physical(p)); }
    @Override public RegistryAccess registryAccess() { return level.registryAccess(); }
    @Override public DimensionType dimensionType() { return level.dimensionType(); }
    @Override public LevelData getLevelData() { throw new OutsideChart(); }
    @Override public FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
    @Override public Holder<Biome> getBiome(BlockPos p) { return level.getBiome(physical(p)); }
    @Override public Holder<Biome> getUncachedNoiseBiome(int x,int y,int z) {
        return getBiome(new BlockPos(QuartPos.toBlock(x),QuartPos.toBlock(y),QuartPos.toBlock(z)));
    }

    // These operations expose absolute columns, raw writers, or external side
    // effects. They are not needed by vanilla tree growth. Fail before commit
    // rather than handing a mod a Level whose coordinates mean something else.
    @Override public ServerLevel getLevel() { throw new OutsideChart(); }
    @Override public MinecraftServer getServer() { throw new OutsideChart(); }
    @Override public BiomeManager getBiomeManager() { throw new OutsideChart(); }
    @Override public int getSeaLevel() { throw new OutsideChart(); }
    @Override public LevelLightEngine getLightEngine() { throw new OutsideChart(); }
    @Override public int getHeight(Heightmap.Types type,int x,int z) { throw new OutsideChart(); }
    @Override public ChunkAccess getChunk(int x,int z,ChunkStatus status,boolean load) { throw new OutsideChart(); }
    @Override public boolean hasChunk(int x,int z) { throw new OutsideChart(); }
    @Override public ChunkSource getChunkSource() { throw new OutsideChart(); }
    @Override public BlockGetter getChunkForCollisions(int x,int z) { throw new OutsideChart(); }
    @Override public WorldBorder getWorldBorder() { throw new OutsideChart(); }
    @Override public List<Entity> getEntities(@Nullable Entity e,AABB box,Predicate<? super Entity> test) { throw new OutsideChart(); }
    @Override public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity,T> type,AABB box,Predicate<? super T> test) { throw new OutsideChart(); }
    @Override public List<? extends Player> players() { throw new OutsideChart(); }
    @Override public boolean destroyBlock(BlockPos p,boolean drop,@Nullable Entity entity,int depth) { throw new OutsideChart(); }
    @Override public void playSound(@Nullable Player player,BlockPos p,SoundEvent sound,SoundSource type,float volume,float pitch) { throw new OutsideChart(); }
    @Override public void addParticle(ParticleOptions particle,double x,double y,double z,double vx,double vy,double vz) { throw new OutsideChart(); }
    @Override public void levelEvent(@Nullable Player player,int event,BlockPos p,int data) { throw new OutsideChart(); }
    @Override public void gameEvent(Holder<GameEvent> event,Vec3 pos,GameEvent.Context context) { throw new OutsideChart(); }
}
