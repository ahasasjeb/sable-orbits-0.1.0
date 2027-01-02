package lvjia.nadir.world;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Production plot data + the real vanilla survival, neighbour-update and bonemeal paths. */
@EventBusSubscriber(modid = Nadir.ID)
public final class SurfaceBlockChecks {
    private static final java.util.List<String> failures = new java.util.ArrayList<>();
    private static void scenario(String name,Runnable test) {
        try { test.run(); }
        catch (RuntimeException | AssertionError failure) {
            failures.add(name+": "+failure.getMessage());
            com.mojang.logging.LogUtils.getLogger().error("SURFACE_TEST_FAILURE "+name,failure);
        }
    }
    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }
    @SubscribeEvent
    public static void test(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick=server.getTickCount();
        if (tick < 14 || tick != 14 && (tick < 42 || tick%10 != 2)) return;
        var level = server.overworld();
        var container = SubLevelContainer.getContainer(level);
        var body = Nadir.system(level, container).find(container, Celestial.EARTH);
        var center = body.getPlot().getCenterBlock();
        boolean baseline = Boolean.getBoolean("nadir.blocks.baseline");
        if (tick != 14) {
            if (baseline) return;
            var nether = server.getLevel(Level.NETHER);
            var np = new BlockPos(1, 90, 1);
            for (var f : SurfaceFrame.values()) {
                var p = center.relative(f.up, Celestial.EARTH.width()/2 + 9).relative(f.east, 2);
                if (level.getRawBrightness(p,0)<8 && tick < 152) return;
            }
            for (var f : SurfaceFrame.values()) {
                var p = center.relative(f.up, Celestial.EARTH.width()/2 + 9).relative(f.east, 2);
                scenario("region/"+f, () -> {
                    var region=SurfaceFrame.sectionView(level,(p.getX()>>4)-1,(p.getZ()>>4)-1);
                    check(region.sableOrbits$surfaceFrame(p)==f,"mesh region used wrong plot chart "+f);
                    check(region.sableOrbits$surfaceFrame(p.offset(96,0,0))==SurfaceFrame.TOP,"mesh region escaped captured columns "+f);
                });
                scenario("place/"+f, () -> scenarios(level,p,f));
                scenario("tree/"+f, () -> tree(level,p.relative(f.up,12),f));
                scenario("mushrooms/"+f, () -> SurfaceMushroomChecks.run(level,f.offset(p,-15,7,-5),f));
                scenario("furnishings/"+f, () -> furnishings(level,p.relative(f.south,8),f));
            }
            scenario("Moon/side", () -> {
                var moon=Nadir.system(level,container).find(container,Celestial.MOON);
                var p=moon.getPlot().getCenterBlock().relative(Direction.SOUTH,Celestial.MOON.width()/2+4);
                check(SurfaceFrame.at(level,p)==SurfaceFrame.FRONT,"Moon not in registered chart");
                level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
                level.setBlock(p.north(),Blocks.DIRT.defaultBlockState(),18);
                place(level,p.north(),Direction.SOUTH,Items.DANDELION);
                check(level.getBlockState(p).is(Blocks.DANDELION),"flower on lunar south face");
                level.removeBlock(p.north(),false);
                check(level.isEmptyBlock(p),"lunar flower lost soil but survived");
            });
            scenario("overworld outside plots", () -> {
                var p=new BlockPos(7,95,7);
                check(PlanetAtlas.frame(level,p)==null,"mistakenly found a planet in ordinary storage");
                level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
                level.setBlock(p.below(),Blocks.AIR.defaultBlockState(),18);
                level.setBlock(p.west(),Blocks.DIRT.defaultBlockState(),18);
                check(!Blocks.DANDELION.defaultBlockState().canSurvive(level,p),"non-plot walls grew a flower");
                level.setBlock(p.below(),Blocks.DIRT.defaultBlockState(),18);
                place(level,p.below(),Direction.UP,Items.DANDELION);
                check(level.getBlockState(p).is(Blocks.DANDELION),"ordinary Y+ flower placement broken");
            });
            check(SurfaceFrame.at(nether,np)==SurfaceFrame.TOP,"non-planet dimension misclassified");
            scenario("ordinary Nether", () -> scenarios(nether,np,SurfaceFrame.TOP));
            scenario("ordinary Nether mushrooms", () -> SurfaceMushroomChecks.run(nether,np.offset(-15,7,-5),SurfaceFrame.TOP));
            scenario("ordinary Nether furnishings", () -> furnishings(nether,np.south(8),SurfaceFrame.TOP));
            scenario("frozen camera", () -> lvjia.nadir.imaging.scene.SurfaceOutlineChecks.check(center,level.getHeight(),level.getMinBuildHeight()));
            if (!failures.isEmpty()) {
                com.mojang.logging.LogUtils.getLogger().error("SURFACE_TEST_FAILURES {}",failures);
                server.halt(false);
                return;
            }
            com.mojang.logging.LogUtils.getLogger().info("SURFACE_BLOCKS_PASS game interactions on six plot faces + ordinary Nether");
            server.halt(false);
            return;
        }
        int supported = 0, grown = 0;
        for (var f : SurfaceFrame.values()) {
            var p = center.relative(f.up, Celestial.EARTH.width()/2 + 7).relative(f.east, 2);
            check(SurfaceFrame.at(level,p)==f, "wrong frame "+f);
            for (int i=-2;i<=2;i++) for(int j=-2;j<=2;j++) for(int k=-1;k<=3;k++)
                level.setBlock(p.relative(f.east,i).relative(f.south,j).relative(f.up,k),Blocks.AIR.defaultBlockState(),18);
            level.setBlock(p.relative(f.down),Blocks.DIRT.defaultBlockState(),18);
            var shortGrass = Blocks.SHORT_GRASS.defaultBlockState();
            boolean survives = shortGrass.canSurvive(level,p);
            if (survives) supported++;
            level.setBlock(p,shortGrass,18);
            ((BonemealableBlock)Blocks.SHORT_GRASS).performBonemeal(level,level.random,p,shortGrass);
            boolean pair=level.getBlockState(p).is(Blocks.TALL_GRASS) && level.getBlockState(p.relative(f.up)).is(Blocks.TALL_GRASS)
                    && level.getBlockState(p.relative(f.up)).getValue(DoublePlantBlock.HALF)==DoubleBlockHalf.UPPER;
            if(pair) grown++;
            System.out.println("SURFACE_BLOCK_FACE "+f+" soil="+survives+" grown="+pair);
            if(!baseline){check(survives&&pair,"grass growth "+f);level.removeBlock(p.relative(f.down),false);check(level.isEmptyBlock(p)&&level.isEmptyBlock(p.relative(f.up)),"support removal "+f);}
        }
        check(baseline ? supported<6 && grown<6 : supported==6 && grown==6, "all six baseline/changed");
        if (baseline) {
            com.mojang.logging.LogUtils.getLogger().info("SURFACE_BLOCKS_PASS baseline=true soil={} growth={}",supported,grown);
            server.halt(false);
            return;
        }
        for (var f : SurfaceFrame.values()) {
            var p=center.relative(f.up,Celestial.EARTH.width()/2+9).relative(f.east,2);
            prepare(level,p,f);
        }
        prepare(server.getLevel(Level.NETHER),new BlockPos(1,90,1),SurfaceFrame.TOP);
    }

    static BlockHitResult hit(BlockPos support, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(support).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.5)), face, support, false);
    }

    static void place(ServerLevel level, BlockPos support, Direction face, Item item) {
        var player = FakePlayerFactory.getMinecraft(level);
        var stack = new ItemStack(item);
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var ctx = new BlockPlaceContext(player,InteractionHand.MAIN_HAND,stack,hit(support,face));
        check(((BlockItem)item).place(ctx).consumesAction(), "item placement "+item+" "+face);
    }

    private static void prepare(ServerLevel level, BlockPos p, SurfaceFrame f) {
        for (int i=-4; i<=4; i++) for (int j=-4;j<=4;j++) for(int k=-2;k<=4;k++)
            level.setBlock(f.offset(p,i,k,j), Blocks.AIR.defaultBlockState(),18);
        // Setting glowstone and testing crop survival in the very same tick is
        // invalid: the server light worker must first propagate emitted light.
        level.setBlock(f.offset(p,-2,1,0),Blocks.GLOWSTONE.defaultBlockState(),3);
    }

    private static void scenarios(ServerLevel level, BlockPos p, SurfaceFrame f) {
        var floor = p.relative(f.down);
        var stone=p.relative(f.east,3);
        level.setBlock(stone,Blocks.STONE.defaultBlockState(),18);
        level.setBlock(stone.above(),Blocks.OAK_SLAB.defaultBlockState(),18);
        // Same pair of states + global UP on all six faces. An ordinary
        // state-only culling cache would incorrectly reuse the first result.
        check(Block.shouldRenderFace(level.getBlockState(stone),level,stone,Direction.UP,stone.above())==(f.up!=Direction.UP),
                "position-dependent partial-face culling "+f);
        level.setBlock(stone,Blocks.AIR.defaultBlockState(),18);
        level.setBlock(stone.above(),Blocks.AIR.defaultBlockState(),18);
        var upper = p.relative(f.up);
        com.mojang.logging.LogUtils.getLogger().info("SURFACE_BLOCK_LIGHT {} {} raw={} block={}",level.dimension(),f,
                level.getRawBrightness(p,0),level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,p));
        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);
        place(level,floor,f.up,Items.DANDELION);
        check(level.getBlockState(p).is(Blocks.DANDELION),"dandelion "+f);
        level.removeBlock(floor,false);
        check(level.isEmptyBlock(p),"unsupported flower "+f);

        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);
        boolean guardNeighbour = f.up != Direction.UP && f.up != Direction.DOWN;
        if (guardNeighbour) level.setBlock(p.above(), Blocks.DIAMOND_BLOCK.defaultBlockState(),18);
        place(level,floor,f.up,Items.PEONY);
        check(level.getBlockState(p).is(Blocks.PEONY) && level.getBlockState(upper).getValue(DoublePlantBlock.HALF)==DoubleBlockHalf.UPPER,"peony "+f);
        var baseOffset=level.getBlockState(p).getOffset(level,p);
        check(baseOffset.equals(level.getBlockState(upper).getOffset(level,upper)),"double plant seam "+f);
        if (guardNeighbour) {
            check(level.getBlockState(p.above()).is(Blocks.DIAMOND_BLOCK),"double-height deleted unrelated neighbour "+f);
            level.setBlock(p.above(),Blocks.AIR.defaultBlockState(),18);
        }
        level.removeBlock(upper,false);
        check(level.isEmptyBlock(p),"one half left behind "+f);

        var peonyFeature = new net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration(
                net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider.simple(Blocks.PEONY));
        var feature = net.minecraft.world.level.levelgen.feature.Feature.SIMPLE_BLOCK;
        level.setBlock(upper, Blocks.DIAMOND_BLOCK.defaultBlockState(),18);
        check(!feature.place(peonyFeature,level,level.getChunkSource().getGenerator(),level.random,p)
                && level.isEmptyBlock(p) && level.getBlockState(upper).is(Blocks.DIAMOND_BLOCK),
                "flower feature overwrote a clearance blocker "+f);
        level.removeBlock(upper,false);
        if (guardNeighbour) level.setBlock(p.above(),Blocks.DIAMOND_BLOCK.defaultBlockState(),18);
        check(feature.place(peonyFeature,level,level.getChunkSource().getGenerator(),level.random,p)
                && level.getBlockState(upper).is(Blocks.PEONY),"flower feature used the wrong clearance "+f);
        if (guardNeighbour) {
            check(level.getBlockState(p.above()).is(Blocks.DIAMOND_BLOCK),"flower feature overwrote tangent neighbour "+f);
            level.removeBlock(p.above(),false);
        }
        level.removeBlock(upper,false);

        level.setBlock(upper,Blocks.STONE.defaultBlockState(),18);
        place(level,upper,f.down,Items.HANGING_ROOTS);
        check(level.getBlockState(p).is(Blocks.HANGING_ROOTS),"hanging roots "+f);
        level.removeBlock(upper,false);
        check(level.isEmptyBlock(p),"floating roots "+f);
        level.setBlock(upper,Blocks.STONE.defaultBlockState(),18);
        place(level,upper,f.down,Items.SPORE_BLOSSOM);
        check(level.getBlockState(p).is(Blocks.SPORE_BLOSSOM),"spore blossom "+f);
        level.removeBlock(upper,false);
        check(level.isEmptyBlock(p),"floating blossom "+f);

        var bark=p.relative(f.east);
        level.setBlock(bark,Blocks.JUNGLE_LOG.defaultBlockState(),18);
        place(level,bark,f.east.getOpposite(),Items.COCOA_BEANS);
        check(level.getBlockState(p).is(Blocks.COCOA),"cocoa attachment "+f);
        level.removeBlock(bark,false);
        check(level.isEmptyBlock(p),"cocoa floating "+f);
        level.setBlock(bark,Blocks.STONE.defaultBlockState(),18);
        place(level,bark,f.east.getOpposite(),Items.VINE);
        check(level.getBlockState(p).is(Blocks.VINE),"vine attachment "+f);
        level.removeBlock(bark,false);
        check(level.isEmptyBlock(p),"vine floating "+f);

        level.setBlock(floor,Blocks.CLAY.defaultBlockState(),18);
        if (guardNeighbour) level.setBlock(p.above(),Blocks.DIAMOND_BLOCK.defaultBlockState(),18);
        place(level,floor,f.up,Items.SMALL_DRIPLEAF);
        check(level.getBlockState(upper).is(Blocks.SMALL_DRIPLEAF) &&
                level.getBlockState(upper).getValue(SmallDripleafBlock.FACING)==level.getBlockState(p).getValue(SmallDripleafBlock.FACING),
                "small dripleaf upper/heading "+f);
        if (guardNeighbour) {
            check(level.getBlockState(p.above()).is(Blocks.DIAMOND_BLOCK),"small dripleaf deleted tangent neighbour "+f);
            level.setBlock(p.above(),Blocks.AIR.defaultBlockState(),18);
        }
        ((BonemealableBlock)Blocks.SMALL_DRIPLEAF).performBonemeal(level,level.random,upper,level.getBlockState(upper));
        int leafHeight=0;
        while(leafHeight<5 && level.getBlockState(p.relative(f.up,leafHeight)).is(Blocks.BIG_DRIPLEAF_STEM)) leafHeight++;
        check(leafHeight>=1 && leafHeight<=4 && level.getBlockState(p.relative(f.up,leafHeight)).is(Blocks.BIG_DRIPLEAF),"big dripleaf column "+f);
        for(int i=0;i<=leafHeight;i++)level.setBlock(p.relative(f.up,i),Blocks.AIR.defaultBlockState(),18);
        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);

        var player = FakePlayerFactory.getMinecraft(level);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_HOE));
        Items.IRON_HOE.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit(floor,f.up)));
        check(level.getBlockState(floor).is(Blocks.FARMLAND),"actual hoe till "+f);
        level.setBlock(floor.relative(f.south,3),Blocks.WATER.defaultBlockState(),18);
        var soil=level.getBlockState(floor);
        soil.randomTick(level,floor,level.random);
        check(level.getBlockState(floor).getValue(FarmBlock.MOISTURE)==7,"tangent irrigation "+f);
        scenario("wheat/"+level.dimension()+"/"+f, () -> {
            check(CropBlock.hasSufficientLight(level,p),"not enough propagated fixture light for crops: "+f+" "+level.getRawBrightness(p,0));
            place(level,floor,f.up,Items.WHEAT_SEEDS);
            ((BonemealableBlock)Blocks.WHEAT).performBonemeal(level,level.random,p,level.getBlockState(p));
            check(level.getBlockState(p).getValue(CropBlock.AGE)>0,"wheat growth "+f);
        });
        level.setBlock(p,Blocks.AIR.defaultBlockState(),18);
        level.setBlock(p.relative(f.east),Blocks.AIR.defaultBlockState(),18);

        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.IRON_SHOVEL));
        Items.IRON_SHOVEL.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit(floor,f.up)));
        check(level.getBlockState(floor).is(Blocks.DIRT_PATH),"shovel "+f);
        level.setBlock(floor,Blocks.GRASS_BLOCK.defaultBlockState(),18);
        place(level,floor,f.up,Items.SNOW);
        check(level.getBlockState(floor).getValue(SnowyDirtBlock.SNOWY),"snowy face "+f);
        place(level,p,f.up,Items.SNOW);
        check(level.getBlockState(p).getValue(SnowLayerBlock.LAYERS)==2,"stack snow "+f);
        level.removeBlock(p,false);
        check(!level.getBlockState(floor).getValue(SnowyDirtBlock.SNOWY),"snowy cleared "+f);

        place(level,floor,f.up,Items.WHITE_CARPET);
        check(level.getBlockState(p).is(Blocks.WHITE_CARPET),"carpet "+f);
        check(nearThickness(level.getBlockState(p).getShape(level,p),f,1.0/16),"carpet shape "+f);
        level.removeBlock(p,false);
        place(level,floor,f.up,Items.OAK_SLAB);
        var slab = level.getBlockState(p);
        check(slab.getValue(SlabBlock.TYPE)==SlabType.BOTTOM,"slab half "+f);
        check(nearThickness(slab.getShape(level,p),f,.5) && nearThickness(slab.getCollisionShape(level,p),f,.5)
                && nearThickness(slab.getCollisionShape(level,p,CollisionContext.empty()),f,.5),"outline / collision "+f);
        check(slab.isFaceSturdy(level,p,f.down) && !slab.isFaceSturdy(level,p,f.up),"support face "+f);
        place(level,p,f.up,Items.OAK_SLAB);
        check(level.getBlockState(p).getValue(SlabBlock.TYPE)==SlabType.DOUBLE,"stack slabs "+f);
        level.removeBlock(p,false);
        for (var heading : new Direction[]{Direction.SOUTH, Direction.WEST}) {
            // Aim in actual world space, not with a conveniently pre-unfolded fake yaw.
            // Local SOUTH on a side panel points along plot +Y.
            var physical=f.toPlot(heading);
            var world=new org.joml.Vector3d(physical.getStepX(),physical.getStepY(),physical.getStepZ());
            var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,p);
            if (body!=null) body.logicalPose().orientation().transform(world);
            player.setYRot((float)Math.toDegrees(Math.atan2(-world.x,world.z)));
            player.setXRot((float)Math.toDegrees(Math.atan2(-world.y,Math.hypot(world.x,world.z))));
            place(level,floor,f.up,Items.OAK_STAIRS);
            var stair=level.getBlockState(p);
            check(stair.getValue(StairBlock.HALF)==Half.BOTTOM && stair.getValue(StairBlock.FACING)==heading,
                    "stair half/tangent heading "+f+" expected="+heading+" actual="+stair+" look="+world);
            level.removeBlock(p,false);
        }

        place(level,floor,f.up,Items.OAK_DOOR);
        var door=level.getBlockState(p);
        check(door.is(Blocks.OAK_DOOR) && level.getBlockState(upper).getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER,"two-cell door "+f);
        ((DoorBlock)Blocks.OAK_DOOR).setOpen(player,level,door,p,true);
        check(level.getBlockState(upper).getValue(DoorBlock.OPEN),"other door half did not open "+f);
        level.removeBlock(floor,false);
        check(level.isEmptyBlock(p)&&level.isEmptyBlock(upper),"unsupported door "+f);
        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);
        place(level,floor,f.up,Items.OAK_TRAPDOOR);
        check(nearThickness(level.getBlockState(p).getShape(level,p),f,3.0/16),"trapdoor shape "+f);
        level.removeBlock(p,false);
        place(level,floor,f.up,Items.TORCH);
        check(level.getBlockState(p).is(Blocks.TORCH),"floor was not chosen for upright torch "+f);
        level.removeBlock(p,false);
        var wall=p.relative(f.east.getOpposite());
        level.setBlock(wall,Blocks.STONE.defaultBlockState(),18);
        place(level,wall,f.east,Items.SOUL_TORCH);
        check(level.getBlockState(p).is(Blocks.SOUL_WALL_TORCH),"wall torch "+f);
        level.removeBlock(wall,false);
        check(level.isEmptyBlock(p),"unattached wall torch survived "+f);
        place(level,floor,f.up,Items.REDSTONE_TORCH);
        var red=level.getBlockState(p);
        check(red.getSignal(level,p,f.up)==0 && red.getSignal(level,p,f.east)==15
                && red.getDirectSignal(level,p,f.down)==15,"redstone torch signal "+f);
        level.removeBlock(p,false);
        level.setBlock(floor,Blocks.SAND.defaultBlockState(),18);
        place(level,floor,f.up,Items.CACTUS);
        var cactus=Blocks.CACTUS.defaultBlockState().setValue(CactusBlock.AGE,15);
        level.setBlock(p,cactus,18);
        cactus.randomTick(level,p,level.random);
        check(level.getBlockState(upper).is(Blocks.CACTUS),"cactus grows into air "+f);
        level.setBlock(p.relative(f.east),Blocks.STONE.defaultBlockState(),18);
        check(!cactus.canSurvive(level,p),"tangent cactus obstruction "+f);
        level.setBlock(p.relative(f.east),Blocks.AIR.defaultBlockState(),18);
        level.setBlock(upper,Blocks.AIR.defaultBlockState(),18);
        level.setBlock(p,Blocks.AIR.defaultBlockState(),18);

        level.setBlock(floor,Blocks.DIRT.defaultBlockState(),18);
        level.setBlock(floor.relative(f.south),Blocks.WATER.defaultBlockState(),18);
        place(level,floor,f.up,Items.SUGAR_CANE);
        var cane=Blocks.SUGAR_CANE.defaultBlockState().setValue(SugarCaneBlock.AGE,15);
        level.setBlock(p,cane,18);
        cane.randomTick(level,p,level.random);
        check(level.getBlockState(upper).is(Blocks.SUGAR_CANE),"cane growth "+f);
        level.setBlock(upper,Blocks.AIR.defaultBlockState(),18);
        level.setBlock(p,Blocks.AIR.defaultBlockState(),18);

        place(level,floor,f.up,Items.BAMBOO);
        var sprout=level.getBlockState(p);
        check(sprout.is(Blocks.BAMBOO_SAPLING),"bamboo shoot "+f);
        ((BonemealableBlock)sprout.getBlock()).performBonemeal(level,level.random,p,sprout);
        check(level.getBlockState(upper).is(Blocks.BAMBOO)&&level.getBlockState(p).is(Blocks.BAMBOO),"bamboo growth "+f);
        var stem=level.getBlockState(p);
        check(stem.getOffset(level,p).equals(level.getBlockState(upper).getOffset(level,upper)),"bamboo kink "+f);
        ((BonemealableBlock)stem.getBlock()).performBonemeal(level,level.random,p,stem);
        check(level.getBlockState(upper.relative(f.up)).is(Blocks.BAMBOO),"bamboo second growth "+f);
        com.mojang.logging.LogUtils.getLogger().info("SURFACE_BLOCK_PLAY {} {} passed interaction/soil/columns/shape",level.dimension(),f);
    }

    private static void tree(ServerLevel level,BlockPos root,SurfaceFrame f) {
        var dirt = root.relative(f.down);
        level.setBlock(dirt,Blocks.DIRT.defaultBlockState(),18);
        place(level,dirt,f.up,Items.OAK_SAPLING);
        var grower=(SaplingBlock)Blocks.OAK_SAPLING;
        var blocker=root.relative(f.up,2);
        level.setBlock(blocker,Blocks.DIAMOND_BLOCK.defaultBlockState(),18);
        var random=net.minecraft.util.RandomSource.create(347);
        for(int i=0;i<2;i++) grower.performBonemeal(level,random,root,level.getBlockState(root));
        check(level.getBlockState(root).is(Blocks.OAK_SAPLING) && level.getBlockState(blocker).is(Blocks.DIAMOND_BLOCK)
                && level.isEmptyBlock(root.relative(f.up)),"blocked tree failed to roll back "+f);
        level.removeBlock(blocker,false);
        grower.performBonemeal(level,random,root,level.getBlockState(root));
        for (int i=0;i<3;i++) {
            var trunk=level.getBlockState(root.relative(f.up,i));
            check(trunk.is(Blocks.OAK_LOG) && trunk.getValue(RotatedPillarBlock.AXIS)==f.up.getAxis(),"native oak trunk "+i+" "+f);
        }
        int leaves=0;
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) for (int h=2;h<=12;h++){
            var state=level.getBlockState(f.offset(root,x,h,z));
            if (state.is(Blocks.OAK_LEAVES) && state.getValue(LeavesBlock.DISTANCE)<7) leaves++;
        }
        check(leaves>=20,"missing or disconnected crown "+f+" "+leaves);
        if (f == SurfaceFrame.RIGHT) {
            var corner=f.offset(root,0,0,14);
            var dark=(SaplingBlock)Blocks.DARK_OAK_SAPLING;
            for(int x=0;x<2;x++) for(int z=0;z<2;z++){
                var p=f.offset(corner,x,0,z);
                level.setBlock(p.relative(f.down),Blocks.DIRT.defaultBlockState(),18);
                place(level,p.relative(f.down),f.up,Items.DARK_OAK_SAPLING);
            }
            for(int i=0;i<2;i++) dark.performBonemeal(level,random,corner,level.getBlockState(corner));
            for(int x=0;x<2;x++) for(int z=0;z<2;z++)
                check(level.getBlockState(f.offset(corner,x,1,z)).is(Blocks.DARK_OAK_LOG),"tangent 2x2 dark oak "+f);
        }
        com.mojang.logging.LogUtils.getLogger().info("SURFACE_TREE {} {} linked leaves",f,leaves);
    }

    private static void furnishings(ServerLevel level,BlockPos p,SurfaceFrame f) {
        // A separate plot patch, outside the previously planted garden.
        for(int a=-2;a<=2;a++) for(int b=-2;b<=2;b++) for(int c=-1;c<=2;c++)
            level.setBlock(f.offset(p,a,c,b),Blocks.AIR.defaultBlockState(),18);
        var floor=p.relative(f.down);
        var ceiling=p.relative(f.up);
        var stone=Blocks.STONE.defaultBlockState();
        level.setBlock(floor,stone,18);
        place(level,floor,f.up,Items.LANTERN);
        var lantern=level.getBlockState(p);
        check(lantern.is(Blocks.LANTERN)&&!lantern.getValue(LanternBlock.HANGING)
                && nearThickness(lantern.getShape(level,p),f,9.0/16),"standing lantern "+f);
        level.removeBlock(floor,false);
        check(level.isEmptyBlock(p),"floating lantern "+f);
        level.setBlock(ceiling,stone,18);
        place(level,ceiling,f.down,Items.SOUL_LANTERN);
        check(level.getBlockState(p).getValue(LanternBlock.HANGING),"hanging lantern "+f);
        level.removeBlock(ceiling,false);
        check(level.isEmptyBlock(p),"floating hanging lantern "+f);

        level.setBlock(floor,stone,18);
        var player=FakePlayerFactory.getMinecraft(level);
        place(level,floor,f.up,Items.FLOWER_POT);
        var flower=new ItemStack(Items.DANDELION);
        player.setItemInHand(InteractionHand.MAIN_HAND,flower);
        level.getBlockState(p).useItemOn(flower,level,player,InteractionHand.MAIN_HAND,hit(p,f.up));
        check(level.getBlockState(p).is(Blocks.POTTED_DANDELION),"flower pot accepts plant "+f);
        check(nearThickness(level.getBlockState(p).getShape(level,p),f,6.0/16),"flower pot orientation "+f);
        level.removeBlock(p,false);

        place(level,floor,f.up,Items.CANDLE);
        place(level,p,f.up,Items.CANDLE);
        var candle=level.getBlockState(p);
        check(candle.getValue(CandleBlock.CANDLES)==2 && nearThickness(candle.getShape(level,p),f,6.0/16),"stack candle "+f);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.FLINT_AND_STEEL));
        Items.FLINT_AND_STEEL.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit(p,f.up)));
        check(level.getBlockState(p).getValue(CandleBlock.LIT)&&level.getBlockState(p).getLightEmission()==6,"light candles "+f);
        AbstractCandleBlock.extinguish(player,level.getBlockState(p),level,p);
        check(!level.getBlockState(p).getValue(CandleBlock.LIT),"extinguish candles "+f);
        level.removeBlock(p,false);

        place(level,floor,f.up,Items.CAKE);
        var cake=level.getBlockState(p);
        check(nearThickness(cake.getCollisionShape(level,p),f,.5),"cake collision "+f);
        var stack=new ItemStack(Items.CANDLE);
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        cake.useItemOn(stack,level,player,InteractionHand.MAIN_HAND,hit(p,f.up));
        check(level.getBlockState(p).is(Blocks.CANDLE_CAKE),"cake accepts candle "+f);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.FLINT_AND_STEEL));
        Items.FLINT_AND_STEEL.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit(p,f.up)));
        check(level.getBlockState(p).getValue(CandleCakeBlock.LIT),"candle cake light "+f);
        player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        var wickHit=new BlockHitResult(Vec3.atCenterOf(p).add(Vec3.atLowerCornerOf(f.up.getNormal()).scale(.25)),f.up,p,false);
        level.getBlockState(p).useItemOn(ItemStack.EMPTY,level,player,InteractionHand.MAIN_HAND,wickHit);
        check(!level.getBlockState(p).getValue(CandleCakeBlock.LIT),"local candle hit "+f);
        player.getFoodData().setFoodLevel(12);
        level.getBlockState(p).useWithoutItem(level,player,hit(p,f.east));
        check(level.getBlockState(p).is(Blocks.CAKE)&&level.getBlockState(p).getValue(CakeBlock.BITES)==1,"eat a slice "+f);
        level.removeBlock(floor,false);
        check(level.isEmptyBlock(p),"unsupported cake "+f);

        level.setBlock(floor,stone,18);
        aim(level,p,player,f.south);
        place(level,floor,f.up,Items.OAK_SIGN);
        check(level.getBlockState(p).is(Blocks.OAK_SIGN)&& level.getBlockState(p).getValue(StandingSignBlock.ROTATION)==8,
                "standing sign locally facing player "+f+" "+level.getBlockState(p));
        verifySign(level,p,f,player);
        level.removeBlock(floor,false);
        check(level.isEmptyBlock(p),"unsupported sign "+f);
        var wall=p.relative(f.south);
        level.setBlock(wall,stone,18);
        place(level,wall,f.south.getOpposite(),Items.OAK_SIGN);
        check(level.getBlockState(p).is(Blocks.OAK_WALL_SIGN)&&level.getBlockState(p).getValue(WallSignBlock.FACING)==Direction.NORTH,"wall sign "+f);
        verifySign(level,p,f,player);
        level.removeBlock(wall,false);
        check(level.isEmptyBlock(p),"unsupported wall sign "+f);
        com.mojang.logging.LogUtils.getLogger().info("SURFACE_FURNISHINGS {} {} passed lanterns, pots, candles/cake and ordinary signs",
                level.dimension(),f);
    }

    private static void aim(ServerLevel level,BlockPos p,net.minecraft.world.entity.player.Player player,Direction direction) {
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,p);
        var look=new org.joml.Vector3d(direction.getStepX(),direction.getStepY(),direction.getStepZ());
        if(body!=null) body.logicalPose().orientation().transform(look);
        player.setYRot((float)Math.toDegrees(Math.atan2(-look.x,look.z)));
        player.setXRot((float)Math.toDegrees(Math.atan2(-look.y,Math.hypot(look.x,look.z))));
    }

    private static void verifySign(ServerLevel level,BlockPos p,SurfaceFrame f,net.minecraft.world.entity.player.Player player) {
        var sign=(net.minecraft.world.level.block.entity.SignBlockEntity)level.getBlockEntity(p);
        var state=sign.getBlockState();
        var block=(SignBlock)state.getBlock();
        var old=player.position();
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,p);
        try {
            var c=block.getSignHitboxCenterPosition(state);
            var center=f.rotate(c.x-.5,c.y-.5,c.z-.5).add(Vec3.atCenterOf(p));
            var localYaw=Math.toRadians(block.getYRotationDegrees(state));
            var n=f.rotate(-Math.sin(localYaw),0,Math.cos(localYaw));
            for(int side:new int[]{1,-1}) {
                var q=center.add(n.scale(2*side));
                var v=new org.joml.Vector3d(q.x,q.y,q.z);
                if(body!=null) body.logicalPose().transformPosition(v);
                player.setPos(v.x,v.y,v.z);
                check(sign.isFacingFrontText(player)==(side>0),"sign front/back side "+f+" "+side);
                boolean front=sign.isFacingFrontText(player);
                String text=side>0?"Front":"Back";
                sign.updateText(t -> t.setMessage(0,net.minecraft.network.chat.Component.literal(text)),front);
            }
            check(sign.getFrontText().getMessage(0,false).getString().equals("Front")
                    && sign.getBackText().getMessage(0,false).getString().equals("Back"),"both sign sides "+f);
        } finally {
            player.setPos(old);
        }
    }

    private static boolean nearThickness(VoxelShape shape, SurfaceFrame f,double thickness){
        if(shape.isEmpty()) return false;
        double start=shape.min(f.up.getAxis()), end=shape.max(f.up.getAxis());
        return Math.abs(end-start-thickness)<1e-7 && (f.up.getAxisDirection()==Direction.AxisDirection.POSITIVE
                ? Math.abs(start)<1e-7 : Math.abs(1-end)<1e-7);
    }
}
