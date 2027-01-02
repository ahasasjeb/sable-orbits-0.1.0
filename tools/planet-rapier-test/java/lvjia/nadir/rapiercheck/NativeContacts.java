package lvjia.nadir.rapiercheck;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** The results are measured from genuine Sable/Rapier moving boxes. */
@EventBusSubscriber(modid = Nadir.ID)
public final class NativeContacts {
    private static final boolean MOON_DIAGNOSTIC = Boolean.getBoolean("nadir.rapier.moonDiagnostic");
    private static final boolean RELOAD = Boolean.getBoolean("nadir.rapier.reload");
    private static final List<Lane> lanes = new ArrayList<>();
    private static final HashSet<Long> forced = new HashSet<>();
    private static final HashSet<Long> owned = new HashSet<>();
    private static int created = -1, prepared = -1, total;
    private static boolean controls, overall=true;
    private static final HashMap<Site,Vector3d> previous = new HashMap<>();
    private static final BlockState SLAB = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,SlabType.BOTTOM);
    private static final BlockState STAIR = Blocks.STONE_STAIRS.defaultBlockState()
            .setValue(StairBlock.HALF,Half.BOTTOM).setValue(StairBlock.FACING,Direction.NORTH);

    // Each sweep travels east. The north-facing stair is high in its north half.
    private enum Probe {
        SLAB_SOLID(SLAB,true,-.25,.25), SLAB_OPEN(SLAB,false,.25,-.25),
        STAIR_BASE(STAIR,true,-.25,.25), STAIR_TREAD(STAIR,true,.25,-.25), STAIR_OPEN(STAIR,false,.25,.25),
        FULL_CONTROL(Blocks.STONE.defaultBlockState(),true,.25,.25), AIR_CONTROL(Blocks.AIR.defaultBlockState(),false,-.25,-.25);
        final BlockState state; final boolean hit; final double up,south;
        Probe(BlockState state,boolean hit,double up,double south) {
            this.state=state; this.hit=hit; this.up=up; this.south=south;
        }
    }
    private record Site(ServerSubLevel host,SurfaceFrame frame,BlockPos cell,Probe probe) {
        String label() { return (host==null ? (controls?"ordinary-dimension":"ordinary-block") : host.getName())+" "+frame+" "+probe; }
        Vector3d center() { return new Vector3d(cell.getX()+.5,cell.getY()+.5,cell.getZ()+.5); }
        Vector3d toWorld(Vector3d local) { return host==null ? local : host.logicalPose().transformPosition(local); }
        Vector3d toPlot(Vector3d world) { return host==null ? world : host.logicalPose().transformPositionInverse(world); }
    }
    private static final class Lane {
        final Site site; final BoxPhysicsObject object;
        double furthest = -Double.MAX_VALUE;
        Lane(Site site,BoxPhysicsObject object) { this.site=site; this.object=object; }
        Vector3d position() { return site.toPlot(new Vector3d(object.getPose().position())).sub(site.center()); }
        void sample() {
            if (object.isRemoved()) throw new IllegalStateException("Probe unloaded: "+site.label());
            object.updatePose();
            var p=position(); var d=site.frame.east;
            this.furthest=Math.max(furthest,p.x*d.getStepX()+p.y*d.getStepY()+p.z*d.getStepZ());
        }
        boolean report() {
            // A motionless/missing fixture must not masquerade as a successful impact.
            // Require a forward step into contact but never allow the centre of
            // the box to pass the midpoint of a solid cell. Permit one native
            // substep of depenetration; clear paths must emerge past the far face.
            boolean ok=site.probe.hit ? furthest>-.82 && furthest<-.08 : furthest>.85;
            var p=position();
            LogUtils.getLogger().info(String.format(Locale.ROOT,"NATIVE_CONTACT %s expected=%s maxProgress=%.6f end=(%.5f,%.5f,%.5f) %s",
                    site.label(),site.probe.hit?"hit":"pass",furthest,p.x,p.y,p.z,ok?"PASS":"FAIL"));
            return ok;
        }
    }

    private static List<Site> sites(ServerSubLevel earth,ServerSubLevel moon) {
        var sites=new ArrayList<Site>();
        if (!controls) for (var body:(MOON_DIAGNOSTIC ? List.of(earth,moon) : List.of(earth))) {
            var celestial=body==earth?Celestial.EARTH:Celestial.MOON;
            int radius=celestial.solidRadius()+(body==earth?24:-2);
            for (var face:SurfaceFrame.values()) {
                if (body==moon && face!=SurfaceFrame.RIGHT) continue;
                var origin=body.getPlot().getCenterBlock().relative(face.up,radius);
                for(var p:Probe.values()) sites.add(new Site(body,face,origin.relative(face.south,4*p.ordinal()-12),p));
            }
        }
        // Same state in ordinary, non-plot coordinates of this zero-gravity dimension.
        for(var p:Probe.values()) sites.add(new Site(null,SurfaceFrame.TOP,new BlockPos(177,200,177+4*p.ordinal()),p));
        return sites;
    }
    // Arbitrary rigid bodies are removed if their physical chunk is not ticking.
    // This supplies only the column tickets a nearby player would provide.
    private static boolean warm(ServerLevel level,List<Site> sites) {
        boolean ready=true;
        for(var site:sites) {
            var world=site.toWorld(site.center());
            int cx=(int)Math.floor(world.x)>>4, cz=(int)Math.floor(world.z)>>4;
            for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
                int x=cx+dx,z=cz+dz; long key=ChunkPos.asLong(x,z);
                if(forced.add(key) && level.setChunkForced(x,z,true)) owned.add(key);
                ready &= PhysicsChunkTicketManager.isChunkLoadedEnough(level,x,z);
            }
        }
        return ready;
    }
    private static void fixture(ServerLevel level,Site site) {
        var cell=site.cell; var neighbour=cell.relative(site.frame.south);
        if (!RELOAD) {
            if (site.host!=null) {
                var plot=site.host.getPlot();
                for (var point:List.of(cell,neighbour)) {
                    var cp=new ChunkPos(point);
                    if (!plot.contains(cp)) throw new IllegalStateException("Outside plot "+site.label());
                    if (plot.getChunk(plot.toLocal(cp))==null) plot.newEmptyChunk(cp);
                }
            }
            // Inside the loaded lunar crust, carve an isolated, straight inspection lane.
            // This tests existing lunar sections, not whether a newly invented outlying
            // chunk floating well away from lunar terrain is tracked by the native engine.
            if(site.host!=null && "moon".equals(site.host.getName())) {
                for(int x=-2;x<=5;x++) for(int y=-1;y<=1;y++) for(int z=-1;z<=1;z++)
                    level.setBlockAndUpdate(site.frame.offset(cell,x,y,z),Blocks.AIR.defaultBlockState());
            }
            if (!level.isEmptyBlock(cell) || !level.isEmptyBlock(neighbour)) throw new IllegalStateException("Occupied test cells: "+site.label());
            level.setBlockAndUpdate(cell,site.probe.state);
            // Exercise neighbor rebuilds in addition to direct edits.
            level.setBlockAndUpdate(neighbour,Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(neighbour,Blocks.AIR.defaultBlockState());
        }
        if (level.getBlockState(cell)!=site.probe.state || SurfaceFrame.at(level,cell)!=site.frame)
            throw new IllegalStateException("Unexpected world state/frame for "+site.label()+" at "+cell);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        if (!Boolean.getBoolean("nadir.rapier.test")) return;
        var server=e.getServer(); var level=controls ? server.getLevel(Level.END) : server.overworld(); var c=SubLevelContainer.getContainer(level);
        if (c==null) return;
        var sys=c.physicsSystem(); var pipeline=sys.getPipeline(); int tick=server.getTickCount();
        try {
            if (created<0) {
                if (tick<15) return;
                ServerSubLevel earth=null,moon=null;
                if(!controls) {
                    var solar=Nadir.system(level,c); earth=solar.find(c,Celestial.EARTH); moon=solar.find(c,Celestial.MOON);
                    if (earth==null || MOON_DIAGNOSTIC && moon==null) { if (tick>120) throw new IllegalStateException("No planet template"); return; }
                }
                var sites=sites(earth,moon);
                if (!warm(level,sites)) { if (tick>600) throw new IllegalStateException("Columns never ready"); return; }
                if(prepared<0) {
                    LogUtils.getLogger().info("NATIVE_CONTACT_PHASE dimension={} reload={} locations={}",level.dimension().location(),RELOAD,sites.size());
                    for(var site:sites) fixture(level,site);
                    prepared=tick;
                }
                if(tick-prepared<8) {
                    for(var site:sites) previous.put(site,site.toWorld(site.center()));
                    return;
                }
                for(var site:sites) {
                    var p=site.probe; var face=site.frame; var body=site.host;
                    var delta=face.rotate(-.92,p.up,p.south);
                    var pose=new Pose3d();
                    pose.position().set(site.toWorld(site.center().add(delta.x,delta.y,delta.z)));
                    if (body!=null) pose.orientation().set(body.logicalPose().orientation());
                    var box=new BoxPhysicsObject(pose,new Vector3d(.075),1); sys.addObject(box);
                    var t=face.rotate(22,0,0); var velocity=new Vector3d(t.x,t.y,t.z); var angular=new Vector3d();
                    if (body!=null) {
                        body.logicalPose().orientation().transform(velocity);
                        pipeline.getAngularVelocity(body,angular);
                        // Use the displacement of this exact spot in the last completed world tick.
                        // It includes both engine translation and spin of the moving local frame.
                        velocity.add(site.toWorld(site.center()).sub(previous.get(site)).mul(20));
                    }
                    pipeline.addLinearAndAngularVelocity(box,velocity,angular);
                    if (p==Probe.FULL_CONTROL && (body==null || face==SurfaceFrame.RIGHT)) {
                        LogUtils.getLogger().info("NATIVE_CONTROL_SETUP {} cell={} world={} v={} bounds={} scale={}",
                                site.label(),site.cell,pose.position(),velocity,body==null?"global":body.getPlot().getBoundingBox(),
                                body==null?"1":body.logicalPose().scale());
                    }
                    lanes.add(new Lane(site,box));
                }
                created=tick; return;
            }
            for(var lane:lanes) lane.sample();
            if (tick-created<4) return;
            boolean all=true;
            for(var lane:lanes) {
                all &= lane.report();
                sys.removeObject(lane.object);
            }
            for(long key:owned) level.setChunkForced(ChunkPos.getX(key),ChunkPos.getZ(key),false);
            total+=lanes.size(); overall&=all;
            if(!controls) {
                controls=true; lanes.clear(); previous.clear(); forced.clear(); owned.clear(); created=prepared=-1;
                return;
            }
            LogUtils.getLogger().info("NATIVE_CONTACT_RESULT {} phase={} scope={} lanes={}",overall?"PASS":"FAIL",RELOAD?"reload":"edits",
                    MOON_DIAGNOSTIC?"earth+controls+strictMoon":"earth+controls",total);
            server.halt(false);
        } catch(Throwable failure) {
            LogUtils.getLogger().error("NATIVE_CONTACT_RESULT ERROR",failure);
            server.halt(false);
        }
    }
}
