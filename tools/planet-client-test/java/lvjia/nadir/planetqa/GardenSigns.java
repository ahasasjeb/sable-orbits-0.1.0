package lvjia.nadir.planetqa;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/** Three real viewpoints in one moving plot: two sides of one standing sign, then a wall sign. */
@EventBusSubscriber(modid=Nadir.ID)
public final class GardenSigns {
    private static BlockPos origin;
    private static int next;
    static boolean enabled(){return "1".equals(System.getenv("NADIR_QA_SIGN"));}
    static String name(int shot){return switch(shot){case 0->"standing-front";case 1->"standing-back";case 2->"wall-front";default->throw new IllegalArgumentException();};}
    static BlockPos sign(BlockPos flower,int shot){return shot==2?flower.north():flower.south();}

    static void install(ServerLevel level,BlockPos o) {
        origin=o;
        var flower=o.east(2);
        var floor=Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION,8);
        label(level,sign(flower,0),floor,"NADIR",DyeColor.MAGENTA,"BACK",DyeColor.CYAN);
        // Local north on +X is plot DOWN. Only the exposed side of a wall sign should be readable.
        var wall=sign(flower,2);
        level.setBlockAndUpdate(wall.above(),Blocks.SMOOTH_STONE.defaultBlockState());
        var state=Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING,Direction.NORTH);
        label(level,wall,state,"WALL",DyeColor.RED,"",DyeColor.WHITE);
    }

    private static void label(ServerLevel level,BlockPos at,BlockState state,String front,DyeColor a,String back,DyeColor b) {
        level.setBlockAndUpdate(at,state);
        if(!(level.getBlockEntity(at) instanceof SignBlockEntity sign))throw new IllegalStateException("missing test sign "+at);
        sign.updateText(t->t.setMessage(1,Component.literal(front)).setColor(a).setHasGlowingText(true),true);
        sign.updateText(t->t.setMessage(1,Component.literal(back)).setColor(b).setHasGlowingText(true),false);
        sign.setChanged();
        level.sendBlockUpdated(at,state,state,3);
    }

    @SubscribeEvent public static void next(ServerTickEvent.Post event) throws Exception {
        if(!enabled() || origin==null || next>=3 || !"server".equals(System.getenv("NADIR_QA_ROLE")))return;
        var dir=Path.of(System.getenv("NADIR_QA_DIR"));
        if(!Files.exists(dir.resolve(next==0?"blocks-flowers.result":name(next-1)+".result")))return;
        var actor=event.getServer().getPlayerList().getPlayerByName("NadirActor");
        if(actor==null)return;
        var level=actor.serverLevel();
        var container=SubLevelContainer.getContainer(level);if(container==null)return;
        var earth=Nadir.system(level,container).find(container,Celestial.EARTH);
        if(earth==null)return;
        // Eye height is close to that of the raised sign; signed plot Y sides are opposite.
        var viewer=origin.offset(0,next==1?2:-2,next==2?-1:1);
        SideGarden.standOn(actor,earth,viewer);
        Files.writeString(dir.resolve(name(next)+".ready"),viewer.toShortString());next++;
    }
}
