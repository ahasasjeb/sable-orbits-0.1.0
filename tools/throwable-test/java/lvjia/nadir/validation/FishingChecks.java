package lvjia.nadir.validation;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import java.util.*;

/** Test-only: read native bite timer, never inject bites, loot, or a fake hit. */
final class FishingChecks {
    private static final Logger LOG=LogUtils.getLogger();
    private static final Map<UUID,FloatRun> runs=new HashMap<>();
    private static final List<String> fails=new ArrayList<>();
    private static int catches, nextId, start=-1, readyTicks;
    private static final class FloatRun {
        FakePlayer player; FishingHook hook; ServerSubLevel body; SurfaceFrame face; BlockPos water; Vec3 ownerLocal;
        int ticks,wet, maxGapTicks, firstPoolTick; double maxGap; boolean deep;
    }
    private static void check(boolean ok,String msg){ if(!ok)fails.add(msg); }
    static void caught(ItemFishedEvent e){
        if (runs.containsKey(e.getHookEntity().getUUID()) && !e.getDrops().isEmpty()) catches++;
    }
    private static int nibbles(FishingHook hook){
        try { var field=FishingHook.class.getDeclaredField("nibble");field.setAccessible(true); return field.getInt(hook); }
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static Vec3 axis(Direction direction){return Vec3.atLowerCornerOf(direction.getNormal());}
    private static void cast(ServerLevel level,ServerSubLevel body,SurfaceFrame f,boolean deep){
        var pad=body==null?new BlockPos(0,160,0):body.getPlot().getCenterBlock().relative(f.up,Celestial.EARTH.width()/2-4).relative(f.east,6);
        if(!deep) pad=pad.relative(f.south,16); // separate deliberately shallow negative control
        // Use a pool attached to the planet's contiguous crust, not a detached bowl in orbit.
        // Expose the shaft to local sky even on faces where generated relief rises above it.
        int ceiling=body==null?4:26;
        for(int x=-5;x<=5;x++)for(int z=-5;z<=5;z++)for(int y=-4;y<=ceiling;y++){
            var at=pad.relative(f.east,x).relative(f.up,y).relative(f.south,z);
            var block=(y==-4||(!deep&&y<0)||((Math.abs(x)==5||Math.abs(z)==5)&&y<=0))?Blocks.OBSIDIAN:y<=0?Blocks.WATER:Blocks.AIR;
            level.setBlock(at,block.defaultBlockState(),2);
        }
        // Stand on the left-hand rim and cast slightly down into the middle. Never move
        // the float or choose its velocity; vanilla move(), water entry and reel own the entire path.
        var point=Vec3.atCenterOf(pad).add(axis(f.up).scale(.501+(body==null?0:SurfaceWalker.RADIUS)))
                .add(axis(f.east).scale(-5));
        var feet=body==null?point:body.logicalPose().transformPosition(point);
        var cp=new ChunkPos(BlockPos.containing(feet)); level.setChunkForced(cp.x,cp.z,true);level.getChunk(cp.x,cp.z);
        var p=new FakePlayer(level,new GameProfile(new UUID(423,++nextId),"Float"+nextId));
        p.moveTo(feet.x,feet.y-(body==null?0:SurfaceWalker.RADIUS),feet.z,0,0);
        if(body!=null)((EntityMovementExtension)p).sable$setTrackingSubLevel(body);
        var tangent=body==null?axis(f.east):body.logicalPose().transformNormal(axis(f.east));
        var up=body==null?axis(f.up):body.logicalPose().transformNormal(axis(f.up));
        double slope=-.4; var forward=tangent.add(up.scale(slope)).normalize();
        p.setYRot((float)Math.toDegrees(Math.atan2(-forward.x,forward.z)));p.setXRot((float)-Math.toDegrees(Math.asin(Math.clamp(forward.y,-1,1))));
        var rod=new ItemStack(Items.FISHING_ROD);p.setItemInHand(InteractionHand.MAIN_HAND,rod);
        p.gameMode.useItem(p,level,rod,InteractionHand.MAIN_HAND);
        var hook=p.fishing;if(hook==null)throw new AssertionError("No native rod cast "+f);
        var v=hook.getDeltaMovement(); var release=p.getEyePosition().add(tangent.scale(.3));
        var carrier=body==null?Vec3.ZERO:release.subtract(body.lastPose().transformPosition(body.logicalPose().transformPositionInverse(release)));
        check(hook.position().distanceTo(release)<.002,f+" cast origin "+hook.position().distanceTo(release));
        check(v.subtract(carrier).normalize().dot(forward)>.995 && Math.abs(v.subtract(carrier).length()-(.6+.5*Math.sqrt(1+slope*slope)))<.045,f+" cast velocity "+v);
        var run=new FloatRun();run.hook=hook;run.body=body;run.player=p;run.face=f;run.water=pad;run.ownerLocal=point;run.deep=deep;
        runs.put(hook.getUUID(),run);
    }
    private static boolean nativeOpen(FishingHook hook,BlockPos cell) {
        try {
            var m=FishingHook.class.getDeclaredMethod("calculateOpenWater",BlockPos.class);
            m.setAccessible(true);return (Boolean)m.invoke(hook,cell);
        } catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static String waterGrid(ServerLevel level,FloatRun run,BlockPos cell) {
        StringBuilder layers=new StringBuilder();
        for(int y=-1;y<=2;y++) {
            int water=0,air=0;
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++){
                var at=cell.relative(run.face.east,x).relative(run.face.up,y).relative(run.face.south,z);
                var block=level.getBlockState(at);var fluid=block.getFluidState();
                if(block.isAir() || block.is(Blocks.LILY_PAD)) air++;
                else if(fluid.is(net.minecraft.tags.FluidTags.WATER)&&fluid.isSource()&&block.getCollisionShape(level,at).isEmpty()) water++;
            }
            if(y>-1)layers.append('/');
            layers.append(water).append(':').append(air);
        }
        return layers.toString();
    }
    static void tick(ServerTickEvent.Post e,boolean baseline){
        int now=e.getServer().getTickCount();var level=e.getServer().overworld();
        if(start<0){
            if(now<8)return;if(now>900)throw new AssertionError("Float columns never began entity ticks");
            boolean ready=true;
            if(PlanetaryWorld.isSurface(level)) {
                var c=SubLevelContainer.getContainer(level);var b=c==null?null:Nadir.system(level,c).find(c,Celestial.EARTH);if(b==null)return;
                for(var f:SurfaceFrame.values()){
                    var cell=b.getPlot().getCenterBlock().relative(f.up,Celestial.EARTH.width()/2-4).relative(f.east,6);
                    ready &= ThrowChecks.warm(level,b.logicalPose().transformPosition(Vec3.atCenterOf(cell)));
                    if(f==SurfaceFrame.TOP)ready &= ThrowChecks.warm(level,b.logicalPose().transformPosition(Vec3.atCenterOf(cell.relative(f.south,16))));
                }
            } else ready=ThrowChecks.warm(level, new Vec3(.5,160,.5)) & ThrowChecks.warm(level,new Vec3(.5,160,16.5));
            readyTicks=ready?readyTicks+1:0;if(readyTicks<3)return;start=now;
        }
        int t=30+now-start;
        if(t==30&&!PlanetaryWorld.isSurface(level)){cast(level,null,SurfaceFrame.TOP,true);cast(level,null,SurfaceFrame.TOP,false);}
        else if(t==30){var c=SubLevelContainer.getContainer(level);var b=Nadir.system(level,c).find(c,Celestial.EARTH);if(b==null)throw new AssertionError("no Earth");for(var f:SurfaceFrame.values())cast(level,b,f,true);cast(level,b,SurfaceFrame.TOP,false);}
        if(t>30)for(var it=runs.values().iterator();it.hasNext();){
            var r=it.next();var h=r.hook; var pose=r.body==null?null:r.body.logicalPose();var feet=pose==null?r.ownerLocal:pose.transformPosition(r.ownerLocal);
            ThrowChecks.warm(level,feet);
            r.player.setPos(feet.x,feet.y-(r.body==null?0:SurfaceWalker.RADIUS),feet.z);r.ticks++;
            var offset=(pose==null?h.position():pose.transformPositionInverse(h.position())).subtract(Vec3.atCenterOf(r.water));
            var delta=offset.dot(axis(r.face.up))-.3888889;
            if(t==35 || t==75 || t==145 || t==400 || t==900) {
                var local=pose==null?h.position():pose.transformPositionInverse(h.position());
                var cell=BlockPos.containing(local);
                var bodyCarry=pose==null?Vec3.ZERO:h.position().subtract(r.body.lastPose().transformPosition(local));
                boolean follows=r.body!=null && dev.ryanhcode.sable.Sable.HELPER.getTrackingOrVehicleSubLevel(h)==r.body;
                var velocity=follows?h.getDeltaMovement():h.getDeltaMovement().subtract(bodyCarry);
                var lv=pose==null?velocity:pose.transformNormalInverse(velocity);
                LOG.info("FLOAT_SAMPLE {} tick={} tan={} height={} lateral={} vUp={} vTan={} grid[water:air]={} centerPool={} state={} openNow={} openHeld={} tracked={}",r.face,t,
                        offset.dot(axis(r.face.east)),offset.dot(axis(r.face.up)),offset.dot(axis(r.face.south)),lv.dot(axis(r.face.up)),
                        lv.dot(axis(r.face.east)),waterGrid(level,r,cell),waterGrid(level,r,r.water),level.getFluidState(cell),
                        nativeOpen(h,cell),h.isOpenWaterFishing(),follows);
            }
            if(r.firstPoolTick==0 && !h.isRemoved() && delta<=.05 && delta>=-1.8 &&
                    Math.abs(offset.dot(axis(r.face.east)))<4.5 && Math.abs(offset.dot(axis(r.face.south)))<4.5) r.firstPoolTick=r.ticks;
            if(t>70 && !h.isRemoved()) { r.maxGap=Math.max(r.maxGap,Math.abs(delta)); if(Math.abs(delta)<.25) r.wet++; else r.maxGapTicks++; }
            if(h.isRemoved() || t>70&&nibbles(h)>0 || t>=1100 || baseline&&t>=145){
                boolean bite=nibbles(h)>0;
                check(r.firstPoolTick>0 && r.firstPoolTick<=30,r.face+" cast never naturally entered pool ("+r.firstPoolTick+")");
                check(!h.isRemoved() && bite,r.face+" no native bite; dryTicks="+r.maxGapTicks);
                if(bite)check(h.isOpenWaterFishing()==r.deep,r.face+" native open-water decision does not match deep="+r.deep);
                int before=catches;
                r.player.gameMode.useItem(r.player,level,r.player.getMainHandItem(),InteractionHand.MAIN_HAND);
                check(catches==before+1,r.face+" no native ItemFishedEvent/loot");
                check(r.wet>=Math.max(5,(r.wet+r.maxGapTicks)*.6),r.face+" unstable pool wet="+r.wet+" dry="+r.maxGapTicks);
                LOG.info("FLOAT_FACE {} deep={} tick={} entry={} bite={} open={} nativeLoot={} wet={} dry={} maxGap={}",r.face,r.deep,t,r.firstPoolTick,bite,h.isOpenWaterFishing(),catches==before+1,r.wet,r.maxGapTicks,r.maxGap);it.remove();
            }
        }
        if(t>30&&runs.isEmpty()){
            for(String msg:fails)LOG.warn("FLOAT_MISMATCH {}",msg);
            if(baseline?fails.isEmpty():!fails.isEmpty())throw new AssertionError("Fishing regressions="+fails.size());
            LOG.info("THROWABLE_PASS fishing=true nativeCatches={} reproduced={} baseline={}",catches,fails.size(),baseline);e.getServer().halt(false);
        }
    }
}
