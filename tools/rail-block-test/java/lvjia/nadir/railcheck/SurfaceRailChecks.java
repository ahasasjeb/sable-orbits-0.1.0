package lvjia.nadir.railcheck;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

import static net.minecraft.core.Direction.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;

/** Real item.useOn, redstone neighbor updates, vanilla comparator + scheduled recheck. */
@EventBusSubscriber(modid = Nadir.ID)
public final class SurfaceRailChecks {
    private static final Block[] TYPES = {Blocks.RAIL, Blocks.POWERED_RAIL, Blocks.ACTIVATOR_RAIL, Blocks.DETECTOR_RAIL};
    private static final Direction[] SIDES = {NORTH, EAST, SOUTH, WEST};
    private record Detector(ServerLevel level, BlockPos pos) {}
    private static final List<Detector> pending = new ArrayList<>();
    private static int completeAt, checks;
    private static boolean started;

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick == 5) {
            // Entity sections in non-plot control chunks must be ticking before the first cart spawns.
            for (var level : List.of(server.overworld(),server.getLevel(Level.NETHER)))
                for (int x=-1;x<=0;++x) {
                    level.setChunkForced(x,0,true);
                    level.getChunk(x,0);
                }
        }
        if (tick < 25 || started && tick != completeAt) return;
        try {
            if (!started) {
                var ordinary = new BlockPos(3,96,3);
                // A forced ChunkHolder is not the same thing as a visible EntitySection:
                // wait for real readiness in both controls before inserting any cart.
                for (var control : List.of(server.overworld(),server.getLevel(Level.NETHER))) {
                    if (!control.areEntitiesLoaded(ChunkPos.asLong(ordinary)) || !control.isNaturalSpawningAllowed(ordinary)) {
                        if (tick>320) throw new IllegalStateException("control entity sections not ticking: "+control.dimension());
                        return;
                    }
                }
                started=true;
                var l = server.overworld();
                var c = SubLevelContainer.getContainer(l);
                var center = Nadir.system(l, c).find(c, Celestial.EARTH).getPlot().getCenterBlock();
                int radius = Math.max(20, Celestial.EARTH.width()/2+9);
                boolean baseline = Boolean.getBoolean("nadir.rails.baseline");
                int supported = 0;
                for (var f : SurfaceFrame.values()) {
                    var p = center.relative(f.up, radius);
                    check(PlanetAtlas.frame(l,p) == f, "real planetary chart "+f);
                    preparePlot(l, f, p);
                    clear(l, f, p);
                    var floor = p.relative(f.down);
                    l.setBlock(floor, Blocks.STONE.defaultBlockState(), 18);
                    boolean placed = use(l,p,f,Blocks.RAIL,EAST);
                    if (placed) ++supported;
                    LogUtils.getLogger().info("RAIL_BLOCK_PLACEMENT chart={} result={}",f,placed);
                    if (!baseline) {
                        suite(l, p, f);
                        if (f!=SurfaceFrame.TOP) ForeignRailChecks.prepare(l,f,f.offset(p,0,10,-7));
                    }
                }
                if (baseline) {
                    check(supported == 1, "baseline should place on +Y only: "+supported);
                    LogUtils.getLogger().info("RAIL_BLOCK_RESULT PASS baseline=true itemSupport={}/6",supported);
                    server.halt(false);
                    return;
                }
                check(supported == 6, "planet item support");
                seam(l,center,radius);
                ForeignRailChecks.prepareSeam(l,center,radius);
                var moon = Nadir.system(l,c).find(c,Celestial.MOON).getPlot().getCenterBlock();
                moon(l,moon.relative(SOUTH,Celestial.MOON.width()/2+3));
                // Null chart, including non-plot coordinates in a planetary dimension.
                var n = server.getLevel(Level.NETHER);
                check(PlanetAtlas.frame(l,ordinary)==null && PlanetAtlas.frame(n,ordinary)==null, "ordinary coordinates");
                suite(l, ordinary, SurfaceFrame.TOP);
                suite(n, ordinary, SurfaceFrame.TOP);
                completeAt = tick + 30;
            } else {
                for (var d : pending) check(!d.level.getBlockState(d.pos).getValue(POWERED), "detector didn't release: "+d);
                DispenserRailChecks.verify();
                ForeignRailChecks.verify();
                LogUtils.getLogger().info("RAIL_BLOCK_RESULT PASS baseline=false checks={} delayedDetectors={} charts=6+2",checks,pending.size());
                server.halt(false);
            }
        } catch (Throwable x) {
            LogUtils.getLogger().error("RAIL_BLOCK_FAILURE tick="+tick, x);
            server.halt(false);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
        ++checks;
    }

    /** Allocate through Sable, never via backing-world chunks in the plot address range. */
    static void preparePlot(ServerLevel level, SurfaceFrame f, BlockPos p) {
        var parcel=Sable.HELPER.getContaining(level,p).getPlot();
        for (int x : new int[]{-6,6}) for (int z : new int[]{-2,2}) for (int y : new int[]{-1,2}) {
            var cp=new ChunkPos(f.offset(p,x,y,z));
            if (!parcel.contains(cp)) throw new IllegalArgumentException("outside test plot: "+cp);
            if (parcel.getChunk(parcel.toLocal(cp))==null) parcel.newEmptyChunk(cp);
        }
    }

    /** Only touch fixture rails/air above their private platform; no injected connection states. */
    private static void clear(ServerLevel l, SurfaceFrame f, BlockPos p) {
        for (int x=-6;x<=6;++x) for (int z=-2;z<=2;++z) for (int y=-1;y<=2;++y) {
            var q=f.offset(p,x,y,z);
            var state=y==-1?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState();
            if (l.getBlockState(q)!=state) l.setBlock(q,state,18);
        }
    }

    static boolean use(ServerLevel l, BlockPos p, SurfaceFrame f, Block rail, Direction heading) {
        var player=FakePlayerFactory.getMinecraft(l);
        var look=Vec3.atLowerCornerOf(f.toPlot(heading).getNormal());
        var body=Sable.HELPER.getContaining(l,p);
        if (body!=null) {
            var world=body.logicalPose().orientation().transform(new org.joml.Vector3d(look.x,look.y,look.z));
            look=new Vec3(world.x,world.y,world.z);
        }
        player.setYRot((float)Math.toDegrees(Math.atan2(-look.x,look.z)));
        player.setXRot((float)Math.toDegrees(Math.atan2(-look.y,Math.hypot(look.x,look.z))));
        var stack=new ItemStack(rail.asItem());
        player.setItemInHand(InteractionHand.MAIN_HAND,stack);
        var support=p.relative(f.down);
        var hit=new BlockHitResult(Vec3.atCenterOf(support).add(Vec3.atLowerCornerOf(f.up.getNormal()).scale(.5)),f.up,support,false);
        return stack.useOn(new UseOnContext(player,InteractionHand.MAIN_HAND,hit)).consumesAction()
                && l.getBlockState(p).is(rail);
    }

    static void place(ServerLevel l, BlockPos p, SurfaceFrame f, Block rail, Direction heading) {
        check(use(l,p,f,rail,heading), "item.useOn failed: "+rail+" "+p+" "+f);
    }

    private static RailShape shape(ServerLevel l, BlockPos p) {
        var state=l.getBlockState(p);
        return ((BaseRailBlock)state.getBlock()).getRailDirection(state,l,p,null);
    }

    private static void suite(ServerLevel l, BlockPos p, SurfaceFrame f) {
        for (var rail : TYPES) for (var heading : List.of(EAST,SOUTH)) {
            clear(l,f,p);
            place(l,p,f,rail,heading);
            check(shape(l,p)==(heading==EAST?RailShape.EAST_WEST:RailShape.NORTH_SOUTH), "local placement axis "+f+" "+heading+" "+shape(l,p));
            var s=l.getBlockState(p);
            var bb=s.getShape(l,p).bounds();
            double extent=f.up.getAxis().choose(bb.getXsize(),bb.getYsize(),bb.getZsize());
            double floor=f.up.getAxisDirection()==Direction.AxisDirection.POSITIVE?bb.min(f.up.getAxis()):1-bb.max(f.up.getAxis());
            check(Math.abs(extent-.125)<1e-7 && Math.abs(floor)<1e-7 && s.getCollisionShape(l,p).isEmpty(),
                    "flat pick box + no collision "+f+" "+bb);
            l.removeBlock(p.relative(f.down),false);
            check(l.isEmptyBlock(p),"survived support removal "+f+" "+rail);
        }

        var curves=new RailShape[]{RailShape.NORTH_EAST,RailShape.SOUTH_EAST,RailShape.SOUTH_WEST,RailShape.NORTH_WEST};
        var slopes=new RailShape[]{RailShape.ASCENDING_NORTH,RailShape.ASCENDING_EAST,RailShape.ASCENDING_SOUTH,RailShape.ASCENDING_WEST};
        for (int i=0;i<4;++i) {
            clear(l,f,p);
            var d=f.toPlot(SIDES[i]);
            place(l,p.relative(d),f,Blocks.RAIL,EAST);
            place(l,p.relative(f.toPlot(SIDES[(i+1)%4])),f,Blocks.RAIL,EAST);
            place(l,p,f,Blocks.RAIL,EAST);
            check(shape(l,p)==curves[i],"wrong bend "+f+" "+shape(l,p)+" != "+curves[i]);

            clear(l,f,p);
            var step=p.relative(d);
            l.setBlockAndUpdate(step,Blocks.STONE.defaultBlockState());
            place(l,step.relative(f.up),f,Blocks.RAIL,EAST);
            place(l,p,f,Blocks.RAIL,EAST);
            check(shape(l,p)==slopes[i],"wrong slope "+f+" "+shape(l,p)+" != "+slopes[i]);
            var bb=l.getBlockState(p).getShape(l,p).bounds();
            check(Math.abs(f.up.getAxis().choose(bb.getXsize(),bb.getYsize(),bb.getZsize())-.5)<1e-7,"slope outline "+bb);
            l.removeBlock(step,false);
            check(l.isEmptyBlock(p) && l.isEmptyBlock(step.relative(f.up)), "suspended slope after high support removal "+f);
        }

        clear(l,f,p);
        for (var d : List.of(EAST,WEST,SOUTH)) place(l,p.relative(f.toPlot(d)),f,Blocks.RAIL,EAST);
        place(l,p,f,Blocks.RAIL,NORTH);
        check(shape(l,p)==RailShape.SOUTH_EAST,"unpowered turnout "+f+" "+shape(l,p));
        var switchPower=p.relative(f.up);
        // A lever emits the signal-source neighbor change when the player toggles it.
        // setBlockAndUpdate replacing AIR alone notifies nearby blocks about old AIR.
        l.setBlockAndUpdate(switchPower.relative(f.up),Blocks.STONE.defaultBlockState());
        Direction toward=f.down;
        var lever=Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, toward==UP ? AttachFace.FLOOR
                : toward==DOWN ? AttachFace.CEILING : AttachFace.WALL)
                .setValue(LeverBlock.FACING,toward.getAxis().isHorizontal()?toward:NORTH);
        l.setBlockAndUpdate(switchPower,lever);
        check(lever.canSurvive(l,switchPower),"turnout lever fixture missing a support");
        var hit=new BlockHitResult(Vec3.atCenterOf(switchPower),f.down,switchPower,false);
        lever.useWithoutItem(l,FakePlayerFactory.getMinecraft(l),hit);
        check(l.hasNeighborSignal(p) && shape(l,p)==RailShape.SOUTH_WEST,"powered turnout "+f+" "+shape(l,p)+" signal="+l.hasNeighborSignal(p));
        l.getBlockState(switchPower).useWithoutItem(l,FakePlayerFactory.getMinecraft(l),hit);
        check(shape(l,p)==RailShape.SOUTH_EAST,"turnout reset "+f);

        for (var rail : List.of(Blocks.POWERED_RAIL,Blocks.ACTIVATOR_RAIL)) {
            clear(l,f,p);
            var first=p.relative(f.east,-5);
            for (int i=0;i<10;i++) place(l,first.relative(f.east,i),f,rail,EAST);
            var power=first.relative(f.south);
            l.setBlockAndUpdate(power,Blocks.REDSTONE_BLOCK.defaultBlockState());
            for (int i=0;i<10;i++) check(l.getBlockState(first.relative(f.east,i)).getValue(POWERED)==(i<=8),
                    "wrong 8-rail propagation "+f+" i="+i+" "+rail);
            l.removeBlock(power,false);
            for (int i=0;i<10;i++) check(!l.getBlockState(first.relative(f.east,i)).getValue(POWERED), "stuck power "+f+" "+i);

            // Crossing a one-block rise still conducts, but not through the other type of rail.
            clear(l,f,p);
            for (int i=0;i<=3;++i) l.setBlock(f.offset(p,i,0,0),Blocks.STONE.defaultBlockState(),18);
            for (int i=-3;i<=3;++i) place(l,f.offset(p,i,i<0?0:1,0),f,rail,EAST);
            check(shape(l,f.offset(p,-1,0,0))==RailShape.ASCENDING_EAST,"powered track did not incline "+f);
            var battery=f.offset(p,-3,0,1);
            l.setBlockAndUpdate(battery,Blocks.REDSTONE_BLOCK.defaultBlockState());
            var far=f.offset(p,3,1,0);
            check(l.getBlockState(far).getValue(POWERED),"signal failed to climb "+f);
            l.removeBlock(battery,false);
            var insulating=f.offset(p,1,1,0);
            l.removeBlock(insulating,false);
            place(l,insulating,f,rail==Blocks.POWERED_RAIL?Blocks.ACTIVATOR_RAIL:Blocks.POWERED_RAIL,EAST);
            l.setBlockAndUpdate(battery,Blocks.REDSTONE_BLOCK.defaultBlockState());
            check(!l.getBlockState(far).getValue(POWERED) && !l.getBlockState(insulating).getValue(POWERED),
                    "power crossed incompatible rail types "+f);
            l.removeBlock(battery,false);
        }

        clear(l,f,p);
        place(l,p,f,Blocks.DETECTOR_RAIL,EAST);
        // Vanilla minecarts on moving Sable rails live in plot coordinates, not at the
        // transformed physical-world position where there may be no ticking entity section.
        var spot=Vec3.atCenterOf(p).add(f.rotate(0,-.4375,0));
        var cart=new MinecartChest(l,spot.x,spot.y,spot.z);
        cart.setItem(0,new ItemStack(Items.DIAMOND,64));
        check(l.addFreshEntity(cart),"couldn't add actual chest cart");
        l.getBlockState(p).entityInside(l,p,cart); // native block callback, not a forced powered state
        var detector=l.getBlockState(p);
        boolean pressed=detector.getValue(POWERED);
        int analog=detector.getAnalogOutputSignal(l,p);
        check(pressed && analog>0,"detector missed retained cart/inventory "+f+" pressed="+pressed+" analog="+analog+" spot="+spot);
        for (var d : Direction.values()) check(detector.getDirectSignal(l,p,d)==(d==f.up?15:0),"detector wrong strong output "+d+" "+f);
        cart.discard();
        pending.add(new Detector(l,p));
        DispenserRailChecks.prepare(l,f,p);
        LogUtils.getLogger().info("RAIL_BLOCK_CHART {} {} types=4 bends=4 slopes=4 redstoneSwitch=true powerDistance=8",l.dimension().location(),f);
    }

    private static void moon(ServerLevel level, BlockPos p) {
        var f=SurfaceFrame.FRONT;
        check(PlanetAtlas.frame(level,p)==f, "missing secondary body chart");
        preparePlot(level,f,p);
        for (int x=-1;x<=1;++x) for (int z=-1;z<=1;++z) {
            var q=f.offset(p,x,0,z);
            level.setBlock(q,Blocks.AIR.defaultBlockState(),18);
            level.setBlock(q.relative(f.up),Blocks.AIR.defaultBlockState(),18);
            level.setBlock(q.relative(f.down),Blocks.STONE.defaultBlockState(),18);
        }
        place(level,p.relative(f.toPlot(NORTH)),f,Blocks.RAIL,EAST);
        place(level,p.relative(f.east),f,Blocks.RAIL,EAST);
        place(level,p,f,Blocks.RAIL,EAST);
        check(shape(level,p)==RailShape.NORTH_EAST, "lunar side curve");
        level.removeBlock(p.relative(f.down),false);
        check(level.isEmptyBlock(p), "lunar side support removal");
        LogUtils.getLogger().info("RAIL_BLOCK_MOON FRONT corner=north_east supportRemoval=true");
    }

    private static void seam(ServerLevel l, BlockPos c, int r) {
        // Two genuine placements on different sides of the SAME edge block.
        var corner=c.offset(r,r,0);
        var top=corner.above(); var side=corner.east();
        preparePlot(l,SurfaceFrame.TOP,top);
        preparePlot(l,SurfaceFrame.RIGHT,side);
        l.setBlock(corner,Blocks.STONE.defaultBlockState(),18);
        l.setBlock(top,Blocks.AIR.defaultBlockState(),18);
        l.setBlock(side,Blocks.AIR.defaultBlockState(),18);
        place(l,top,SurfaceFrame.TOP,Blocks.RAIL,NORTH);
        place(l,side,SurfaceFrame.RIGHT,Blocks.RAIL,EAST);
        check(shape(l,top)==RailShape.NORTH_SOUTH && shape(l,side)==RailShape.EAST_WEST,"rail graph falsely crossed cube seam");
    }
}
