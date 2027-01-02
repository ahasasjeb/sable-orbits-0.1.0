package lvjia.nadir.world;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

/** Private columns excavated into two real moving plots (not self-declared normals). */
@EventBusSubscriber(modid = Nadir.ID)
public final class GranularChecks {
    private record Lane(String label, ServerLevel level, BlockPos base, SurfaceFrame frame, Block drop, Block expected) {}
    private static final List<Lane> lanes = new ArrayList<>();
    private static int started;

    private static void shaft(ServerLevel level, String label, SurfaceFrame f, BlockPos base, Block drop, Block fill, Block expected) {
        // Enclose the actual test channel so that it cannot be supported by world -Y by accident.
        for (int h=0;h<=6;h++) {
            var pos=base.relative(f.up,h);
            for(var side:f.sides) level.setBlock(pos.relative(side),Blocks.STONE.defaultBlockState(),18);
            level.setBlock(pos,(h==0||h==6?Blocks.STONE:Blocks.AIR).defaultBlockState(),18);
        }
        level.setBlock(base.relative(f.up),fill.defaultBlockState(),18);
        level.setBlockAndUpdate(base.relative(f.up,4),drop.defaultBlockState());
        lanes.add(new Lane(label,level,base,f,drop,expected));
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        var server = e.getServer();
        var level = server.overworld();
        int tick = server.getTickCount();
        if(tick<20) return;
        if(started==0) {
            var c = SubLevelContainer.getContainer(level);
            var system = Nadir.system(level,c);
            system.generate(c);
            for (var type:new Celestial[]{Celestial.EARTH,Celestial.MOON}) {
                var planet=system.find(c,type);
                for(var f:SurfaceFrame.values()) {
                    var root=planet.getPlot().getCenterBlock().relative(f.up,type.width()/2-7);
                    if(Sable.HELPER.getContaining(level,root)!=planet || PlanetAtlas.frame(level,root)!=f)
                        throw new IllegalStateException("Outside catalogue "+type+" "+f+" "+root);
                    shaft(level,type+"/"+f+"/sand", f,root.relative(f.east,-4),Blocks.RED_SAND,Blocks.AIR,Blocks.RED_SAND);
                    shaft(level,type+"/"+f+"/gravel", f,root,Blocks.GRAVEL,Blocks.SNOW,Blocks.GRAVEL);
                    shaft(level,type+"/"+f+"/powder", f,root.relative(f.east,4),Blocks.BLUE_CONCRETE_POWDER,Blocks.WATER,Blocks.BLUE_CONCRETE);
                }
            }
            var nether=server.getLevel(Level.NETHER);
            nether.setChunkForced(0,0,true);
            shaft(nether,"nether/sand",SurfaceFrame.TOP,new BlockPos(8,100,8),Blocks.RED_SAND,Blocks.AIR,Blocks.RED_SAND);
            started=tick;
            server.tickRateManager().requestGameToSprint(180);
        } else if(tick-started==120) {
            int ok=0;
            for(var l:lanes) {
                var at=l.base.relative(l.frame.up);
                boolean landed=l.level.getBlockState(at).is(l.expected);
                int count=0;
                for(int h=1;h<=5;h++){
                    var v=l.level.getBlockState(l.base.relative(l.frame.up,h));
                    if(v.is(l.drop)||v.is(l.expected)) count++;
                }
                if(landed&&count==1) ok++;
                else LogUtils.getLogger().warn("GRANULAR_MISMATCH {} landing={} count={} source={}",
                        l.label,l.level.getBlockState(at),count,l.level.getBlockState(l.base.relative(l.frame.up,4)));
            }
            boolean baseline=Boolean.getBoolean("nadir.granular.baseline");
            boolean pass=baseline?ok<lanes.size():ok==lanes.size();
            LogUtils.getLogger().info("{} {}/{}",pass?(baseline?"GRANULAR_BASELINE":"GRANULAR_PASS"):"GRANULAR_FAIL",ok,lanes.size());
            server.halt(false);
        }
    }
}
