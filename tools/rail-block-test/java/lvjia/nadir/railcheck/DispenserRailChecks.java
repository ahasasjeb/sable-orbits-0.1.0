package lvjia.nadir.railcheck;

import com.mojang.logging.LogUtils;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.LinkedHashMap;
import java.util.Map;

/** Redstone-powered dispensers in ticking chunks; observe exact initial position at entity join. */
@EventBusSubscriber(modid = Nadir.ID)
public final class DispenserRailChecks {
    enum Pattern { FLAT, SLOPE, ABOVE_FLAT, ABOVE_SLOPE, DOWN_OVER_SLOPE, UP_INTO_FLAT, BLOCKED, NO_TRACK }
    private static final Map<String, Shot> expected = new LinkedHashMap<>();
    private static class Shot {
        final ServerLevel level;
        final BlockPos dispenser;
        final Vec3 spawn; // null = vanilla ejected an item rather than spawning a vehicle
        int carts, items;
        Vec3 actual;
        Shot(ServerLevel level, BlockPos dispenser, Vec3 spawn) { this.level=level; this.dispenser=dispenser; this.spawn=spawn; }
    }

    static void prepare(ServerLevel l, SurfaceFrame f, BlockPos origin) {
        for (var mode : Pattern.values()) {
            int i=mode.ordinal();
            var track=f.offset(origin,4*(i%4)-6,4,6+(i/4)*5);
            if (PlanetAtlas.frame(l,track)!=null) SurfaceRailChecks.preparePlot(l,f,track);
            for (int x=-1;x<=1;++x) for (int z=-1;z<=1;++z) for (int y=-1;y<=3;++y) {
                var pos=f.offset(track,x,y,z);
                l.setBlock(pos,Blocks.AIR.defaultBlockState(),18);
            }
            var spawnHeight=switch(mode) {
                case SLOPE, ABOVE_SLOPE -> .6;
                default -> .1;
            };
            var nozzle=switch(mode) {
                case DOWN_OVER_SLOPE -> f.down;
                case UP_INTO_FLAT -> f.up;
                default -> f.east;
            };
            var source=switch(mode) {
                case ABOVE_FLAT, ABOVE_SLOPE, BLOCKED, NO_TRACK -> f.offset(track,-1,1,0);
                case DOWN_OVER_SLOPE -> track.relative(f.up,2);
                case UP_INTO_FLAT -> track.relative(f.down);
                default -> track.relative(f.east.getOpposite());
            };
            if (mode!=Pattern.NO_TRACK) {
                l.setBlock(track.relative(f.down),Blocks.STONE.defaultBlockState(),18);
                if (mode==Pattern.SLOPE || mode==Pattern.ABOVE_SLOPE || mode==Pattern.DOWN_OVER_SLOPE) {
                    var high=track.relative(f.south);
                    l.setBlock(high,Blocks.STONE.defaultBlockState(),18);
                    SurfaceRailChecks.place(l,high.relative(f.up),f,Blocks.RAIL,Direction.SOUTH);
                }
            }
            // The upward-facing dispenser is also the valid, full support for its outlet rail.
            l.setBlockAndUpdate(source,Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING,nozzle));
            if (mode!=Pattern.NO_TRACK) {
                SurfaceRailChecks.place(l,track,f,Blocks.RAIL,Direction.SOUTH);
                var s=l.getBlockState(track);
                var shape=((BaseRailBlock)s.getBlock()).getRailDirection(s,l,track,null);
                if (shape!=(mode==Pattern.SLOPE || mode==Pattern.ABOVE_SLOPE || mode==Pattern.DOWN_OVER_SLOPE
                        ? RailShape.ASCENDING_SOUTH : RailShape.NORTH_SOUTH)) throw new AssertionError("dispenser track fixture "+mode+" "+shape);
            }
            if (mode==Pattern.BLOCKED) l.setBlockAndUpdate(track.relative(f.up),Blocks.STONE.defaultBlockState());
            var target=mode==Pattern.BLOCKED || mode==Pattern.NO_TRACK ? null
                    : Vec3.atCenterOf(track).add(f.rotate(nozzle==f.east?.125:0,spawnHeight-.5,0));
            String id="NadirRailShot/"+expected.size()+"/"+f+"/"+mode;
            expected.put(id,new Shot(l,source,target));
            var stack=new ItemStack(Items.CHEST_MINECART);
            stack.set(DataComponents.CUSTOM_NAME,Component.literal(id));
            ((DispenserBlockEntity)l.getBlockEntity(source)).setItem(0,stack);
            l.setBlockAndUpdate(source.relative(f.south.getOpposite()),Blocks.REDSTONE_BLOCK.defaultBlockState());
            if (!l.getBlockState(source).getValue(DispenserBlock.TRIGGERED)) throw new AssertionError("not armed: "+id);
        }
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (expected.isEmpty() || !(event.getLevel() instanceof ServerLevel level)) return;
        var entity=event.getEntity();
        Component label=entity instanceof MinecartChest cart ? cart.getCustomName()
                : entity instanceof ItemEntity drop && drop.getItem().is(Items.CHEST_MINECART) ? drop.getItem().get(DataComponents.CUSTOM_NAME) : null;
        if (label==null) return;
        var shot=expected.get(label.getString());
        if (shot==null || level!=shot.level) return;
        if (entity instanceof MinecartChest) {
            shot.carts++;
            shot.actual=entity.position();
        } else shot.items++;
    }

    static void verify() {
        int carts=0, items=0;
        for (var entry : expected.entrySet()) {
            var q=entry.getValue();
            if (!((DispenserBlockEntity)q.level.getBlockEntity(q.dispenser)).isEmpty()
                    || (q.spawn==null ? q.carts!=0 || q.items!=1 :
                            q.carts!=1 || q.items!=0 || q.actual==null || q.actual.distanceTo(q.spawn)>1e-6)) {
                throw new AssertionError(entry.getKey()+" expected="+q.spawn+" actual="+q.actual+" carts="+q.carts+" drops="+q.items);
            }
            carts+=q.carts; items+=q.items;
        }
        if (carts!=48 || items!=16) throw new AssertionError("wrong dispenser scenario counts");
        LogUtils.getLogger().info("RAIL_BLOCK_DISPENSERS PASS cases={} retained={} fallbackItems={} maxAxleErrorTolerance=1e-6",expected.size(),carts,items);
    }
}
