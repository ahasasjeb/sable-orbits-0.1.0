package lvjia.nadir.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.PipeBlock;

/** Real bonemeal on a registered plot. No prebuilt stem/cap or fixture block substitutes. */
final class SurfaceMushroomChecks {
    static void run(ServerLevel level,BlockPos base,SurfaceFrame f) {
        for(boolean red:new boolean[]{false,true}) {
            var p=red?base.relative(f.east,9):base;
            var small=red?Blocks.RED_MUSHROOM:Blocks.BROWN_MUSHROOM;
            var cap=red?Blocks.RED_MUSHROOM_BLOCK:Blocks.BROWN_MUSHROOM_BLOCK;
            // Both fixtures are small, completely separate clear volumes in the disposable plot.
            for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)for(int h=-1;h<=13;h++)
                level.setBlock(f.offset(p,x,h,z),Blocks.AIR.defaultBlockState(),18);
            var soil=p.relative(f.down);
            level.setBlock(soil,Blocks.MYCELIUM.defaultBlockState(),18);
            // The pre-fix call in MushroomBlock.growMushroom was this actual configured
            // feature on the real level. On non-top faces it looked for soil at ordinary Y-1.
            if(f!=SurfaceFrame.TOP) {
                var original=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                        .getHolderOrThrow(red?TreeFeatures.HUGE_RED_MUSHROOM:TreeFeatures.HUGE_BROWN_MUSHROOM).value();
                require(!original.place(level,level.getChunkSource().getGenerator(),RandomSource.create(41),p),"flat control grew without global soil");
            }
            var state=small.defaultBlockState();
            require(state.canSurvive(level,p),"small mushroom cannot stand on local mycelium");
            SurfaceBlockChecks.place(level,soil,f.up,small.asItem());
            require(level.getBlockState(p).is(small),"small mushroom item did not plant");
            var blocked=p.relative(f.up,2);
            level.setBlockAndUpdate(blocked,Blocks.DIAMOND_BLOCK.defaultBlockState());
            require(!((MushroomBlock)small).growMushroom(level,p,state,RandomSource.create(41))
                    && level.getBlockState(p).is(small) && level.isEmptyBlock(p.relative(f.up))
                    && level.getBlockState(blocked).is(Blocks.DIAMOND_BLOCK),"blocked growth lost plant, blocker or partially committed");
            level.removeBlock(blocked,false);
            ItemStack meal=new ItemStack(Items.BONE_MEAL,64);
            var player=FakePlayerFactory.getMinecraft(level);
            player.setItemInHand(InteractionHand.MAIN_HAND,meal);
            var use=new UseOnContext(player,InteractionHand.MAIN_HAND,SurfaceBlockChecks.hit(p,f.up));
            for(int i=0;i<64&&level.getBlockState(p).is(small);i++)
                require(Items.BONE_MEAL.useOn(use).consumesAction(),"bonemeal rejected the small mushroom");
            int height=0;
            while(height<=12&&level.getBlockState(p.relative(f.up,height)).is(Blocks.MUSHROOM_STEM))height++;
            require(height>=4 && height<=12,"stem not upright, height="+height);
            var top=p.relative(f.up,height);
            var head=level.getBlockState(top);
            require(head.is(cap) && head.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(f.up)),"missing cap or outward texture");
            require(level.getBlockState(top.relative(f.east)).is(cap) && level.getBlockState(top.relative(f.south)).is(cap),
                    "cap does not reach both tangent axes");
            require(level.getBlockState(soil).is(Blocks.MYCELIUM),"growth damaged soil");
            com.mojang.logging.LogUtils.getLogger().info("SURFACE_MUSHROOM {} {} {} stem={}",level.dimension(),f,red?"red":"brown",height);
        }
    }
    private static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
}
