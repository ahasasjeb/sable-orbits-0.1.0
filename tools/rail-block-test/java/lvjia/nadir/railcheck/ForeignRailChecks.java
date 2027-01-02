package lvjia.nadir.railcheck;

import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.RailState;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.LinkedHashMap;
import java.util.Map;

import static net.minecraft.core.Direction.*;

@EventBusSubscriber(modid=Nadir.ID)
public final class ForeignRailChecks {
    private static final Map<String, Probe> shots = new LinkedHashMap<>();
    private static final class Probe {
        final ServerLevel level;
        final BlockPos source;
        final Vec3 expected;
        int count;
        Vec3 observed;
        Probe(ServerLevel level, BlockPos source, Vec3 expected) {
            this.level=level; this.source=source; this.expected=expected;
        }
    }

    static void prepare(ServerLevel l, SurfaceFrame f, BlockPos origin) {
        var rail=AllBlocks.CONTROLLER_RAIL.get();
        for (boolean airOutlet : new boolean[]{false,true}) {
            var p=origin.relative(f.east, airOutlet?4:-4);
            SurfaceRailChecks.preparePlot(l,f,p);
            for (int x=-2;x<=2;x++) for (int y=-2;y<=3;y++) for (int z=-2;z<=2;z++)
                if (l.getBlockState(p.offset(x,y,z))!=Blocks.AIR.defaultBlockState())
                    l.setBlock(p.offset(x,y,z),Blocks.AIR.defaultBlockState(),18);
            if (PlanetAtlas.frame(l,p)!=f) throw new AssertionError("foreign fixture left face "+f);
            l.setBlock(p.below(),Blocks.STONE.defaultBlockState(),18);
            // Intentionally place using WORLD UP on a non-top chart. There is no new face-local support.
            SurfaceRailChecks.place(l,p,SurfaceFrame.TOP,rail,EAST);
            var s=l.getBlockState(p);
            var shape=rail.getRailDirection(s,l,p,null);
            // Sable already converts the ordinary placement context from live
            // world look to plot coordinates. Its original horizontal direction
            // is the reference, not the fake player's raw global yaw.
            var player=FakePlayerFactory.getMinecraft(l);
            var item=new ItemStack(rail);
            var hit=new BlockHitResult(Vec3.atCenterOf(p.below()).add(0,.5,0),UP,p.below(),false);
            var direction=new BlockPlaceContext(player,InteractionHand.MAIN_HAND,item,hit).getHorizontalDirection();
            var worldAxis=direction.getAxis();
            if (SurfaceBlocks.upright(s) || !shape.name().equals(worldAxis==Direction.Axis.X?"EAST_WEST":"NORTH_SOUTH"))
                throw new AssertionError("foreign rail heading should remain plot-horizontal "+p+" "+shape+" contextDirection="+direction);
            var bounds=s.getShape(l,p).bounds();
            if (bounds.minY!=0 || bounds.maxY!=.125 || bounds.getXsize()!=1 || bounds.getZsize()!=1)
                throw new AssertionError("foreign rail outline was rotated: "+bounds);
            if (!s.canSurvive(l,p)) throw new AssertionError("foreign rail lost world-Y support");
            l.removeBlock(p.below(),false);
            if (!l.isEmptyBlock(p)) throw new AssertionError("foreign rail survived loss of world-Y support");
            l.setBlock(p.below(),Blocks.STONE.defaultBlockState(),18);
            SurfaceRailChecks.place(l,p,SurfaceFrame.TOP,rail,EAST);
            var links=new RailState(l,p,l.getBlockState(p)).getConnections();
            var opposite=direction.getOpposite();
            if (!links.contains(p.relative(direction)) || !links.contains(p.relative(opposite)) || links.size()!=2)
                throw new AssertionError("foreign RailState got rotated endpoints "+links);
            var source=p.north(1).above(airOutlet?1:0);
            l.setBlockAndUpdate(source,Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING,SOUTH));
            String id="NadirForeignRail/"+f+"/"+airOutlet;
            var expected=Vec3.atCenterOf(p).add(0,-.4,.125);
            shots.put(id,new Probe(l,source,expected));
            var stack=new ItemStack(Items.CHEST_MINECART);
            stack.set(DataComponents.CUSTOM_NAME,Component.literal(id));
            ((DispenserBlockEntity)l.getBlockEntity(source)).setItem(0,stack);
            l.setBlockAndUpdate(source.west(),Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
    }

    /** Even on an unrotated TOP chart, a vanilla-Y fallback must not suppress
     * a foreign rail just below it across the mathematical cube-face boundary. */
    static void prepareSeam(ServerLevel level, BlockPos center, int radius) {
        var outlet=center.offset(radius,radius,-4);
        var rail=outlet.below();
        if (PlanetAtlas.frame(level,outlet)!=SurfaceFrame.TOP || PlanetAtlas.frame(level,rail)!=SurfaceFrame.RIGHT)
            throw new AssertionError("seam fixture not on the face boundary");
        SurfaceRailChecks.preparePlot(level,SurfaceFrame.TOP,outlet);
        for (int x=-1;x<=1;++x) for (int y=-2;y<=2;++y) for (int z=-1;z<=1;++z)
            level.setBlock(outlet.offset(x,y,z),Blocks.AIR.defaultBlockState(),18);
        level.setBlock(rail.below(),Blocks.STONE.defaultBlockState(),18);
        SurfaceRailChecks.place(level,rail,SurfaceFrame.TOP,AllBlocks.CONTROLLER_RAIL.get(),EAST);
        var source=outlet.north();
        level.setBlockAndUpdate(source,Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING,SOUTH));
        String id="NadirForeignRail/top-seam";
        shots.put(id,new Probe(level,source,Vec3.atCenterOf(rail).add(0,-.4,.125)));
        var stack=new ItemStack(Items.CHEST_MINECART);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal(id));
        ((DispenserBlockEntity)level.getBlockEntity(source)).setItem(0,stack);
        level.setBlockAndUpdate(source.west(),Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof MinecartChest cart && cart.hasCustomName()) {
            var probe=shots.get(cart.getCustomName().getString());
            if (probe!=null && event.getLevel()==probe.level) {
                probe.count++;
                probe.observed=cart.position();
            }
        }
    }

    static void verify() {
        if (shots.size()!=11) throw new AssertionError("expected five non-top faces with two foreign dispenser patterns plus TOP-edge fallback");
        double maxError=0;
        for (var e:shots.entrySet()) {
            var q=e.getValue();
            if (q.count!=1 || q.observed==null || q.expected.distanceTo(q.observed)>1e-6
                    || !((DispenserBlockEntity)q.level.getBlockEntity(q.source)).isEmpty())
                throw new AssertionError(e.getKey()+" expected="+q.expected+" actual="+q.observed+" count="+q.count);
            maxError=Math.max(maxError,q.expected.distanceTo(q.observed));
        }
        LogUtils.getLogger().info("RAIL_BLOCK_FOREIGN PASS fiveNonTopFaces=5 nativePlacement=true nativeShape=true nativeGraph=true topEdgeFallback=true dispenserCases={} maxAxleError={}",shots.size(),maxError);
    }
}
