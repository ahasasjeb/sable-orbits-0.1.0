package lvjia.nadir.validation;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;

/** The fake player only replaces the network connection, not use(), collision, motion or item effects. */
@EventBusSubscriber(modid=Nadir.ID)
public final class ThrowChecks {
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private static final boolean BASELINE = Boolean.getBoolean("nadir.throw.baseline");
    private static final List<String> failures = new ArrayList<>();
    private static final List<ProjectileStep> steps = new ArrayList<>();
    private static int sequence, observations, impacts, start=-1, readyTicks;
    private static final java.util.IdentityHashMap<ServerLevel,java.util.Set<Long>> warmed=new java.util.IdentityHashMap<>();
    private static final Map<UUID,BlockPos> pads=new HashMap<>();
    private static Entity issued;
    private static boolean arming;

    private record ProjectileStep(ThrowableProjectile entity, Vec3 initial, double gravity, Vec3 frame, Direction side, boolean wet, long born) {
        ProjectileStep(ThrowableProjectile e,Vec3 v,double g,Vec3 f,Direction side,boolean wet){this(e,v,g,f,side,wet,e.level().getGameTime());}
    }
    private static Vec3 vec(Vector3d v) { return new Vec3(v.x,v.y,v.z); }
    private static Vector3d vec(Vec3 v) { return new Vector3d(v.x,v.y,v.z); }
    private static void expect(boolean ok, String message) { if (!ok) failures.add(message); }
    private static String n(double x) { return String.format(Locale.ROOT,"%.6f",x); }

    @SubscribeEvent
    public static void joined(EntityJoinLevelEvent e) {
        if (arming && (e.getEntity() instanceof ThrowableProjectile || e.getEntity() instanceof ItemEntity)) issued=e.getEntity();
    }
    private static ThrowableProjectile use(FakePlayer p, Item item) {
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(item,2));
        p.getCooldowns().removeCooldown(item);
        issued=null; arming=true;
        try { p.gameMode.useItem(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND); }
        finally { arming=false; }
        if (!(issued instanceof ThrowableProjectile shot)) throw new AssertionError("No actual throw from "+item);
        return shot;
    }

    @SubscribeEvent
    public static void caught(net.neoforged.neoforge.event.entity.player.ItemFishedEvent e){
        if(Boolean.getBoolean("nadir.throw.fishing"))FishingChecks.caught(e);
    }
    @SubscribeEvent
    public static void impact(ProjectileImpactEvent e) {
        var pad=pads.remove(e.getProjectile().getUUID());
        if(pad==null) return;
        expect(e.getRayTraceResult() instanceof BlockHitResult hit && pad.equals(hit.getBlockPos()),"wrong impact "+pad+" got="+(e.getRayTraceResult() instanceof BlockHitResult bh?bh.getBlockPos():e.getRayTraceResult().getType())+" at="+e.getRayTraceResult().getLocation());
        impacts++;
    }
    @SubscribeEvent
    public static void run(ServerTickEvent.Post e) {
        if(Boolean.getBoolean("nadir.throw.fishing")){FishingChecks.tick(e,BASELINE);return;}
        int now=e.getServer().getTickCount();
        if(start<0) {
            if(now<8)return;
            if(now>900)throw new AssertionError("Physical columns never became entity-ticking");
            boolean ready=warm(e.getServer().getLevel(Level.NETHER),new Vec3(.5,160,.5));
            var level=e.getServer().overworld();
            if(PlanetaryWorld.isSurface(level)) {
                var c=SubLevelContainer.getContainer(level); var body=c==null?null:Nadir.system(level,c).find(c,Celestial.EARTH);
                if(body==null)return;
                for(var f:lvjia.nadir.world.SurfaceFrame.values()) for(int lateral:new int[]{-8,0,8}) {
                    var at=body.getPlot().getCenterBlock().relative(f.up,Celestial.EARTH.width()/2-2).relative(f.east,lateral);
                    ready &= warm(level,body.logicalPose().transformPosition(Vec3.atCenterOf(at)));
                }
            } else ready &= warm(level,new Vec3(.5,160,.5));
            readyTicks=ready?readyTicks+1:0;
            if(readyTicks<3)return;
            start=now; LOG.info("THROW_READY tick={} columns={}",now,warmed.values().stream().mapToInt(java.util.Set::size).sum());
        }
        int t=30+now-start;
        if (t==30) {
            var level=e.getServer().overworld();
            vanilla(e.getServer().getLevel(Level.NETHER));
            if (PlanetaryWorld.isSurface(level)) {
                var c=SubLevelContainer.getContainer(level); var b=Nadir.system(level,c).find(c,Celestial.EARTH);
                if (b==null) throw new AssertionError("Missing Earth");
                for (var f:Direction.values()) release(level,b,f);
            } else vanilla(level);
        }
        if (t>30 && t<100) {
            steps.removeIf(step->{
                if (step.entity.tickCount==0 && !step.entity.isRemoved()) return false;
                afterTick(step); observations++; return true;
            });
        }
        if (t==45 && PlanetaryWorld.isSurface(e.getServer().overworld())) {
            var level=e.getServer().overworld(); var c=SubLevelContainer.getContainer(level);
            var body=Nadir.system(level,c).find(c,Celestial.EARTH);
            for(var face:Direction.values()) collision(level,body,face);
        }
        if (t==60 && PlanetaryWorld.isSurface(e.getServer().overworld())) {
            var level=e.getServer().overworld(); var c=SubLevelContainer.getContainer(level);
            var body=Nadir.system(level,c).find(c,Celestial.EARTH);
            for(var face:Direction.values()) water(level,body,face);
        }
        if (t==100) {
            expect(steps.isEmpty(),"entities did not tick: "+steps.size());
            expect(pads.isEmpty(),"missing pad collisions "+pads.values());
            if (!failures.isEmpty()) {
                for (var msg:failures) LOG.warn("THROW_MISMATCH "+msg);
                if (!BASELINE) throw new AssertionError(failures.size()+" throw mismatches");
            } else if (BASELINE) throw new AssertionError("Baseline did not reproduce");
            LOG.info("THROWABLE_PASS actualTicks="+observations+" padHits="+impacts+" reproduced="+failures.size()+" baseline="+BASELINE);
            e.getServer().halt(false);
        }
    }
    /** A level.getChunk() return is not the same as the entity manager ticking that column.
     * A real connected traveller already supplies tickets. Match that precondition for FakePlayer
     * so the planet cannot travel beneath a frozen throw while the fixture is still loading. */
    static boolean warm(ServerLevel level,Vec3 p) {
        var pos=BlockPos.containing(p); var cp=new ChunkPos(pos); var set=warmed.computeIfAbsent(level,k->new java.util.HashSet<>());
        boolean ready=true;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
            var x=cp.x+dx;var z=cp.z+dz;
            if(set.add(ChunkPos.asLong(x,z)))level.setChunkForced(x,z,true);
            ready &= level.isPositionEntityTicking(new BlockPos(x*16+8,pos.getY(),z*16+8));
        }
        return ready;
    }
    private static FakePlayer player(ServerLevel level,Vec3 p) {
        if(!level.isPositionEntityTicking(BlockPos.containing(p)))throw new AssertionError("Probe left warmed columns: "+p);
        var user=new FakePlayer(level,new GameProfile(new UUID(38,++sequence),"Throw"+sequence));
        user.moveTo(p.x,p.y,p.z,0,0); return user;
    }
    private static void vanilla(ServerLevel level) {
        var p=player(level,new Vec3(0.5,160,0.5)); p.setOnGround(true); p.setKnownMovement(Vec3.ZERO);
        for(var item:List.of(Items.SNOWBALL,Items.EGG,Items.ENDER_PEARL,Items.SPLASH_POTION,Items.EXPERIENCE_BOTTLE)) {
            var s=use(p,item);
            expect(s.position().distanceTo(new Vec3(p.getX(),p.getEyeY()-.1f,p.getZ()))<1e-8,"ordinary "+level.dimension()+" "+item+" launch");
            double g=item==Items.EXPERIENCE_BOTTLE?.07:item==Items.SPLASH_POTION?.05:.03;
            steps.add(new ProjectileStep(s,s.getDeltaMovement(),g,Vec3.ZERO,null,false));
        }
        var drop=p.drop(new ItemStack(Items.STONE),false,true);
        expect(drop!=null&&drop.position().distanceTo(new Vec3(p.getX(),p.getEyeY()-.3f,p.getZ()))<1e-8,"ordinary "+level.dimension()+" drop");
        if(drop!=null)drop.discard();
    }
    private static lvjia.nadir.world.SurfaceFrame frame(Direction up) {
        for(var f:lvjia.nadir.world.SurfaceFrame.values()) if(f.up==up)return f;
        throw new AssertionError(up);
    }
    private static void air(ServerLevel level,BlockPos base,Direction up,int below,int above,int radius) {
        var f=frame(up);
        for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++)for(int y=below;y<=above;y++)
            level.setBlock(base.relative(f.east,x).relative(up,y).relative(f.south,z),Blocks.AIR.defaultBlockState(),2);
    }
    private static void release(ServerLevel level,ServerSubLevel body,Direction face) {
        var center=body.getPlot().getCenterBlock();
        var axis=Vec3.atLowerCornerOf(face.getNormal());
        var base=center.relative(face,Celestial.EARTH.width()/2-3);
        // Generated Earth's relief reaches +18; do not mistake a real hillside hit
        // for an acceleration failure. Only the candidate's disposable plot is edited.
        air(level,base,face,-1,5,3);
        var local=Vec3.atCenterOf(base).add(axis);
        var at=body.logicalPose().transformPosition(local);
        var user=player(level,at.subtract(0,SurfaceWalker.RADIUS,0));
        ((EntityMovementExtension) user).sable$setTrackingSubLevel(body);
        OrbitalSpace.setOffset(user,Math.rint(OrbitalSpace.global(body,vec(at)).y-at.y));
        var surface=SurfaceWalker.surface(user);
        if(surface==null) throw new AssertionError("Missing ground frame at "+face);
        var up=vec(surface.worldUp());
        // From a side look along local +Y, a direction lost by vanilla's onGround/world-Y filter.
        var tangent=body.logicalPose().transformNormal(face.getAxis().isVertical()?new Vec3(0,0,1):new Vec3(0,1,0)).normalize();
        user.setYRot((float)Math.toDegrees(Math.atan2(-tangent.x,tangent.z)));
        user.setXRot((float)-Math.toDegrees(Math.asin(tangent.y)));
        user.setOnGround(true); user.setKnownMovement(Vec3.ZERO);
        var eye=user.getEyePosition();
        for(var item:List.of(Items.SNOWBALL,Items.EGG,Items.ENDER_PEARL,Items.SPLASH_POTION,Items.EXPERIENCE_BOTTLE)) {
            var shot=use(user,item);
            double err=shot.position().distanceTo(eye.subtract(up.scale(.1f)));
            expect(err<1e-6,face+" "+item+" release error="+n(err));
            expect(OrbitalSpace.offset(shot)==OrbitalSpace.offset(user),face+" chart");
            var frame=body.logicalPose().transformPosition(body.lastPose().transformPositionInverse(shot.position())).subtract(shot.position());
            double angleUp=shot.getDeltaMovement().subtract(frame).normalize().dot(up);
            if (item==Items.SPLASH_POTION || item==Items.EXPERIENCE_BOTTLE)
                expect(angleUp>.20,face+" "+item+" local loft="+n(angleUp));
            double g=item==Items.EXPERIENCE_BOTTLE?.07:item==Items.SPLASH_POTION?.05:.03;
            steps.add(new ProjectileStep(shot,shot.getDeltaMovement(),g,frame,face,false));
            if (item==Items.SNOWBALL) LOG.info("THROW_FACE "+face+" releaseError="+n(err)+" frameSpeed="+n(frame.length())+" localLoft="+n(angleUp));
        }
        // Exact no-spread controls: validate carry once, grounded tangent inheritance
        // (including world Y), airborne normal, and unchanged base speed.
        for(boolean grounded:List.of(true,false)) {
            var shot=new Snowball(level,user);
            var known=tangent.scale(.23).add(up.scale(.13)); user.setKnownMovement(known); user.setOnGround(grounded);
            shot.shootFromRotation(user,user.getXRot(),user.getYRot(),0,1.5F,0);
            var carrier=shot.position().subtract(body.lastPose().transformPosition(body.logicalPose().transformPositionInverse(shot.position())));
            var expected=tangent.scale(1.5).add(grounded?tangent.scale(.23):known).add(carrier);
            expect(shot.getDeltaMovement().distanceTo(expected)<.002,face+" motion grounded="+grounded+" err="+n(shot.getDeltaMovement().distanceTo(expected)));
        }
        user.setOnGround(true); user.setKnownMovement(Vec3.ZERO);
        var drop=user.drop(new ItemStack(Items.STONE),false,true);
        if(drop==null) throw new AssertionError("No Q drop");
        double err=drop.position().distanceTo(eye.subtract(up.scale(.3f)));
        expect(err<1e-6,face+" Q release="+n(err));
        expect(drop.getDeltaMovement().dot(tangent)>.265,face+" Q aim");
        drop.discard();
        // Unnamed drops still have the releasing player's explicit chart and must not be
        // re-rotated by the separate unowned block-drop path when they join the world.
        var unnamed=user.drop(new ItemStack(Items.STONE),false,false);
        expect(unnamed!=null && unnamed.getOwner()==null && unnamed.getDeltaMovement().dot(tangent)>.265,
                face+" unnamed Q double rotation");
        if(unnamed!=null) unnamed.discard();
        var scatter=user.drop(new ItemStack(Items.STONE),true,false);
        expect(scatter!=null && Math.abs(scatter.getDeltaMovement().dot(up)-.2f)<1e-5,
                face+" scatter not in tangent plane");
        if(scatter!=null)scatter.discard();
        var coast=use(user,Items.SNOWBALL);
        coast.setNoGravity(true);
        var coastFrame=coast.position().subtract(body.lastPose().transformPosition(body.logicalPose().transformPositionInverse(coast.position())));
        steps.add(new ProjectileStep(coast,coast.getDeltaMovement(),0,coastFrame,face,false));
        // Even an explicitly unnamed toss from another tracked hull is NOT terrain loot.
        // Borrow a second actual Sable body solely to force the walker guard; do not move it.
        var c=SubLevelContainer.getContainer(level); var other=Nadir.system(level,c).find(c,Celestial.MOON);
        if(other==null)throw new AssertionError("No independent body for frame exclusion");
        ((EntityMovementExtension)user).sable$setTrackingSubLevel(other);
        expect(SurfaceWalker.surface(user)==null,face+" unrelated tracking frame must bypass planet walker");
        var foreign=user.drop(new ItemStack(Items.STONE),false,false);
        var raw=Vec3.directionFromRotation(user.getXRot(),user.getYRot());
        var jitter=foreign==null?Vec3.ZERO:foreign.getDeltaMovement().subtract(raw.scale(.3f));
        expect(foreign!=null && foreign.position().distanceTo(new Vec3(user.getX(),user.getEyeY()-.3f,user.getZ()))<1e-7
                && Math.hypot(jitter.x,jitter.z)<.022 && jitter.y>=-.001 && jitter.y<=.202,
                face+" unrelated Sable frame received a planet rotation");
        if(foreign!=null)foreign.discard();

    }
    private static void collision(ServerLevel level,ServerSubLevel body,Direction face) {
        var f=frame(face);
        var pad=body.getPlot().getCenterBlock().relative(face,Celestial.EARTH.width()/2-4).relative(f.east,-8);
        air(level,pad,face,1,5,2);
        // Connected receiver in the planet, not a detached test block suspended in space.
        for(int y=-3;y<=0;y++)level.setBlock(pad.relative(face,y),Blocks.OBSIDIAN.defaultBlockState(),2);
        var axis=Vec3.atLowerCornerOf(face.getNormal());
        var point=body.logicalPose().transformPosition(Vec3.atCenterOf(pad).add(axis.scale(1.05)));
        var player=player(level,point.subtract(0,SurfaceWalker.RADIUS,0));
        ((EntityMovementExtension)player).sable$setTrackingSubLevel(body);
        var up=vec(SurfaceWalker.surface(player).worldUp());
        player.setYRot((float)Math.toDegrees(Math.atan2(up.x,-up.z)));
        player.setXRot((float)Math.toDegrees(Math.asin(Math.clamp(up.y,-1,1))));
        var shot=use(player,Items.SNOWBALL);
        pads.put(shot.getUUID(),pad);
    }
    /** Isolate the next native drag step from release/spread and from the other face's pad. */
    private static void water(ServerLevel level,ServerSubLevel body,Direction face) {
        var tangent=face.getAxis()==Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        var f=frame(face);
        var cell=body.getPlot().getCenterBlock().relative(face,Celestial.EARTH.width()/2-3).relative(f.east,8);
        for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-2;y<=3;y++) {
            var at=cell.relative(f.east,x).relative(face,y).relative(f.south,z);
            var block=y==-2 || y<=0&&(Math.abs(x)==2||Math.abs(z)==2) ? Blocks.OBSIDIAN : y<=0 ? Blocks.WATER : Blocks.AIR;
            level.setBlock(at,block.defaultBlockState(),2);
        }
        var at=body.logicalPose().transformPosition(Vec3.atCenterOf(cell));
        var user=player(level,at);
        ((EntityMovementExtension)user).sable$setTrackingSubLevel(body);
        var shot=use(user,Items.SNOWBALL);
        shot.setPos(at);
        var carrier=at.subtract(body.lastPose().transformPosition(body.logicalPose().transformPositionInverse(at)));
        shot.setDeltaMovement(carrier.add(body.logicalPose().transformNormal(Vec3.atLowerCornerOf(tangent.getNormal())).scale(.6)));
        steps.add(new ProjectileStep(shot,shot.getDeltaMovement(),.03,carrier,face,true));
    }
    private static void afterTick(ProjectileStep p) {
        var s=p.entity;
        long age=s.level().getGameTime()-p.born;
        expect(s.tickCount==1 && age==1,p.side+" first tick late worldAge="+age+" entityAge="+s.tickCount);
        var surface=PlanetAtlas.near(s);
        var up=surface==null?new Vec3(0,1,0):vec(surface.worldUp());
        var expected=p.initial.subtract(p.frame).scale(p.wet?.8f:.99f).add(p.frame).subtract(up.scale(p.gravity*(surface==null?1:surface.gravity())));
        var delta=s.getDeltaMovement();
        double err=delta.distanceTo(expected);
        expect(!s.isRemoved() && err<.002,p.side+" "+s.getType()+" wet="+p.wet+" tick delta="+n(err)+" ticks="+s.tickCount+" removed="+s.isRemoved()+" pos="+s.position()+" v="+delta+" expected="+expected+" ctor="+p.initial+" surface="+(surface==null?"none":surface.planet().type()));
        s.discard();
    }
}
