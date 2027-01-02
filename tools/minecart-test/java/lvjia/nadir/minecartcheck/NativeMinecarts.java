package lvjia.nadir.minecartcheck;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Item.useOn -> real retained entity -> ordinary dedicated server entity ticks, not a call to the solver. */
@EventBusSubscriber(modid = Nadir.ID)
public final class NativeMinecarts {
    private static final boolean BASELINE = Boolean.getBoolean("nadir.minecart.baseline");
    private static final List<Lane> lanes = new ArrayList<>();
    private static AbstractMinecart joined;
    private static boolean capturing;
    private static int start = -1, stage, complete;
    private static boolean ordinary = true;
    private static final List<String> failures = new ArrayList<>();
    @SubscribeEvent public static void join(EntityJoinLevelEvent e) {
        if (capturing && e.getEntity() instanceof AbstractMinecart cart) joined = cart;
    }
    private static BlockHitResult hit(BlockPos pos, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.49)), face, pos, false);
    }
    static ItemStack use(ServerLevel l, BlockPos clicked, Direction face, Item item) {
        var p = FakePlayerFactory.getMinecraft(l);
        var stack = new ItemStack(item);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        item.useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, hit(clicked,face)));
        return stack;
    }
    static double dot(Vec3 v, Direction d) { return v.x*d.getStepX()+v.y*d.getStepY()+v.z*d.getStepZ(); }
    private record Cell(int x,int h,int z,Item item,boolean power) {}
    private static List<Cell> track() {
        var cells = new ArrayList<Cell>();
        for (int x=-5;x<=2;x++) { boolean boost=x<=-2; cells.add(new Cell(x,x<0?0:1,-4,boost?Items.POWERED_RAIL:Items.RAIL,boost)); }
        for (int z=-3;z<=6;z++) cells.add(new Cell(2,z<=-2?1:0,z,z>=2?Items.POWERED_RAIL:z==0?Items.DETECTOR_RAIL:Items.RAIL,false));
        return cells;
    }
    static class Lane {
        final ServerLevel l; final ServerSubLevel body; final SurfaceFrame f; final BlockPos origin;
        final String label; boolean layout; int laid; AbstractMinecart cart; Pig rider;
        double spawnError, alignError, height, peak, maxZ, minPlate, stopDrift; Vec3 previous, rested;
        boolean turned, desc, occupied, ticked, darkAtLaunch, detectorOn, detectorCleared; int onTrack, offTicks; double physicalShift; Vec3 physicalStart;
        Lane(ServerLevel l,ServerSubLevel body,SurfaceFrame f,BlockPos origin,String label) {
            this.l=l;this.body=body;this.f=f;this.origin=origin;this.label=label;
        }
        BlockPos p(int x,int h,int z) { return f.offset(origin,x,h,z); }
        void set(int x,int h,int z,net.minecraft.world.level.block.Block b) {
            l.setBlockAndUpdate(p(x,h,z),b.defaultBlockState());
        }
        void prepare() {
            // Outside the generated crust, in the SAME moving plot. Allocate any newly touched plot column
            // through Sable (never create backing vanilla chunks at plot storage coordinates).
            if (body!=null) for (int x=-7;x<=4;x++) for(int z=-6;z<=8;z++) for(int h=-2;h<=3;h++) {
                var cp=new ChunkPos(p(x,h,z));var plot=body.getPlot();
                if (!plot.contains(cp)) throw new IllegalStateException("outside test plot");
                if (plot.getChunk(plot.toLocal(cp))==null) plot.newEmptyChunk(cp);
            }
            else {
                for (int x=-7;x<=4;x++) for(int z=-6;z<=8;z++) {
                    var cp = new ChunkPos(p(x,0,z));l.setChunkForced(cp.x,cp.z,true);
                }
            }
            for (int x=-7;x<=4;x++) for(int z=-6;z<=8;z++) for(int h=-1;h<=3;h++) l.setBlock(p(x,h,z),Blocks.AIR.defaultBlockState(),18);
            for (var c:track()) set(c.x,c.h-1,c.z,c.power?Blocks.REDSTONE_BLOCK:Blocks.STONE);
            set(-6,0,-4,Blocks.STONE); // Native powered launch from rest, no injected velocity.
            for (var c:track()) use(l,p(c.x,c.h-1,c.z),f.up,c.item);
            for (var c:track()) if (l.getBlockState(p(c.x,c.h,c.z)).getBlock() == net.minecraft.world.level.block.Block.byItem(c.item)) laid++;
            layout = laid==track().size() && shape(-1,0,-4)==RailShape.ASCENDING_EAST && shape(2,1,-4)==RailShape.SOUTH_WEST
              && shape(2,0,-1)==RailShape.ASCENDING_NORTH && shape(-5,0,-4)==RailShape.EAST_WEST
              && shape(2,0,3)==RailShape.NORTH_SOUTH && l.getBlockState(p(-5,0,-4)).getValue(PoweredRailBlock.POWERED)
              && !l.getBlockState(p(2,0,3)).getValue(PoweredRailBlock.POWERED);
            LogUtils.getLogger().info("CART_LAYOUT {} placed={}/{} uphill={} bend={} downhill={} ok={}",label,laid,track().size(),shape(-1,0,-4),shape(2,1,-4),shape(2,0,-1),layout);
        }
        RailShape shape(int x,int h,int z) {
            var pos=p(x,h,z); var s=l.getBlockState(pos);
            return s.getBlock() instanceof BaseRailBlock b ? b.getRailDirection(s,l,pos,null) : null;
        }
        AbstractMinecart spawn(BlockPos rail, Item item) {
            joined=null;capturing=true;
            try { if(!use(l,rail,f.up,item).isEmpty()) throw new AssertionError("item not consumed "+label+" "+item); }
            finally { capturing=false; }
            if(joined==null) throw new AssertionError("missing entity "+label+" "+item);
            return joined;
        }
        final MinecartEdgeCases edges=new MinecartEdgeCases(this);
        final MinecartFurnaceCases motor=new MinecartFurnaceCases(this);
        boolean signal() {
            var s=l.getBlockState(p(2,0,0));return s.is(Blocks.DETECTOR_RAIL) && s.getValue(DetectorRailBlock.POWERED);
        }
        void launch(int mode) {
            spawnError=100; alignError=0; height=-100;peak=0;maxZ=-100;minPlate=100;stopDrift=0;previous=null;rested=null;turned=false;desc=false;occupied=mode!=1;ticked=false;onTrack=0;offTicks=0;physicalShift=0;
            if (!layout) return;
            if(mode==5) {motor.begin();return;}
            if(mode>=2) { edges.begin(mode);return; }
            darkAtLaunch=!signal();detectorOn=false;detectorCleared=false;
            cart=spawn(p(-5,0,-4),Items.MINECART);
            var reference=Vec3.atCenterOf(p(-5,0,-4)).add(f.rotate(0,-.4375,0));
            spawnError=cart.position().distanceTo(reference);
            if (body!=null) physicalStart=physical(reference); // Physical plot motion must not be mistaken for rail travel.
            if(mode==1) {
                rider=EntityType.PIG.create(l);
                if(rider==null) throw new AssertionError("missing passenger");
                rider.setNoAi(true);rider.setPos(cart.position());l.addFreshEntity(rider);
                occupied=rider.startRiding(cart,true);
            }
        }
        Vec3 physical(Vec3 p) { var v=body.logicalPose().transformPosition(new Vector3d(p.x,p.y,p.z));return new Vec3(v.x,v.y,v.z); }
        void sample(int age,int mode) {
            if(mode==5) {if(layout)motor.sample(age);return;}
            if(mode>=2) {edges.sample(age);return;}
            if(cart==null || cart.isRemoved()) return;
            var v=cart.position().subtract(Vec3.atCenterOf(origin));
            double x=dot(v,f.east),h=dot(v,f.up)+.4375,z=dot(v,f.south);
            ticked |= cart.tickCount>=10;
            if(cart.isOnRails()) onTrack++;else offTicks++;
            if(mode==1) occupied &= rider!=null && rider.getVehicle()==cart;
            if(mode<=1) {
                boolean signal=signal();
                if(signal && Math.abs(z)<1.5) detectorOn=true;
                if(detectorOn && !signal && z>1.6) detectorCleared=true;
                height=Math.max(height,h);maxZ=Math.max(maxZ,z);
                if(x<1.3 && z<-2.5) alignError=Math.max(alignError,Math.abs(z+4));
                if(z>-3.15) {turned |= Math.abs(x-2)<.08;alignError=Math.max(alignError,Math.abs(x-2));}
                if (z>.5 && z<1.9) { minPlate=Math.min(minPlate,Math.abs(h));desc |= Math.abs(h)<.12; }
                if (age==100) rested=cart.position();
                if (age>100 && rested!=null) stopDrift=Math.max(stopDrift,cart.position().distanceTo(rested));
            }
            if (previous!=null) peak=Math.max(peak,cart.position().distanceTo(previous));
            previous=cart.position();
            if(body!=null) physicalShift=Math.max(physicalShift,physical(Vec3.atCenterOf(p(-5,0,-4)).add(f.rotate(0,-.4375,0))).distanceTo(physicalStart));
        }
        boolean evaluate(int mode) {
            if(mode==5) return layout && motor.evaluate();
            if(mode>=2) return layout && edges.evaluate(mode);
            boolean ok=layout && cart!=null && !cart.isRemoved() && spawnError<.02 && ticked && occupied && darkAtLaunch && detectorOn && detectorCleared && turned && desc && height>.85 && height<1.3
               && maxZ>=1.7 && maxZ<5 && alignError<.12 && peak>.25 && peak<.75 && onTrack>=110 && stopDrift<.02;
            LogUtils.getLogger().info(String.format(Locale.ROOT,"CART_ROUTE %s %s count=%d spawn=%.5f courseError=%.4f crest=%.3f turned=%s descended=%s finalZ=%.3f peak=%.3f railTicks=%d idleDrift=%.4f occupied=%s detector=%s/%s/%s planetMoved=%.3f %s",
               label,mode==1?"occupied":"empty",cart==null?0:cart.tickCount,spawnError,alignError,height,turned,desc,maxZ,peak,onTrack,stopDrift,occupied,darkAtLaunch,detectorOn,detectorCleared,physicalShift,ok?"PASS":"FAIL"));
            return ok;
        }
        void clean() {
            edges.clean();motor.clean();
            if(rider!=null) {rider.discard();rider=null;}
            if(cart!=null){cart.discard();cart=null;}
        }
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        var s=e.getServer();int t=s.getTickCount();
        try {
            if (start==-1) {
                if (t<30) return;
                var l=s.overworld();var container=SubLevelContainer.getContainer(l);
                var sys=Nadir.system(l,container);sys.generate(container);var earth=sys.find(container,Celestial.EARTH);
                if(earth==null) { if(t>260) throw new AssertionError("Earth not ready");return; }
                for(var f:SurfaceFrame.values()) lanes.add(new Lane(l,earth,f,earth.getPlot().getCenterBlock().relative(f.up,earthRadius()),"Earth/"+f));
                lanes.add(new Lane(s.getLevel(Level.NETHER),null,SurfaceFrame.TOP,new BlockPos(8,90,8),"Nether/ordinary"));
                for(var a:lanes) a.prepare();
                start=t;return;
            }
            int age=t-start;
            if(age==12) {
                // A forced vanilla chunk is requested asynchronously. Under a busy server, 12 ticks
                // since the ticket was requested do not guarantee a newly spawned control cart ticks.
                for(var a:lanes) if(a.body==null) for(var c:track()) {
                    var rail=a.p(c.x,c.h,c.z);
                    if(!a.l.isPositionEntityTicking(rail) || !a.l.areEntitiesLoaded(ChunkPos.asLong(rail))) {
                        if(t>1200) throw new AssertionError("ordinary entity columns never ready");
                        start++;return;
                    }
                }
                for(var a:lanes)a.launch(stage);return;
            }
            if(age<12) return;
            for(var a:lanes) a.sample(age-12,stage);
            if(age!=137) return;
            for(var a:lanes) {
                boolean ok=a.evaluate(stage);
                if(a.body==null) ordinary &= ok; else if(ok)complete++;else failures.add(a.label+"/"+stage);
                a.clean();
            }
            if(++stage<6) {start=t;return;}
            boolean pass=ordinary && (BASELINE?complete<36:complete==36);
            LogUtils.getLogger().info("{} ordinary={} planetaryCases={}/36 failed={}", pass?(BASELINE?"CART_NATIVE_BASELINE":"CART_NATIVE_PASS"):"CART_NATIVE_FAIL",ordinary,complete,failures);
            s.halt(false);
        } catch(Throwable t1) { LogUtils.getLogger().error("CART_NATIVE_FAIL test exception",t1);s.halt(false); }
    }
    private static int earthRadius() { return Celestial.EARTH.width()/2+4; }
}
