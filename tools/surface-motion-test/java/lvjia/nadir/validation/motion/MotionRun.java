package lvjia.nadir.validation.motion;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetTravel;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import java.io.IOException;
import java.nio.file.*;

/** A real rotating plot runway and two ordinary logged-in players. No packet/remote-pose spoofing. */
@EventBusSubscriber(modid=Nadir.ID)
public final class MotionRun {
    static final boolean RUN = "motion".equals(System.getenv("NADIR_QA_CASE"));
    static final Path DIR = Path.of(System.getenv().getOrDefault("NADIR_QA_DIR","."));
    static final boolean SNOWBALL = "snowball".equals(System.getenv("NADIR_QA_CASE"));
    static final boolean PLANET = !"ordinary".equals(System.getenv("NADIR_QA_WORLD"));
    static String read(String name) {
        try { return Files.readString(DIR.resolve(name)).trim(); } catch(IOException ignored) { return ""; }
    }
    static void write(String name,String value) {
        try {
            var tmp=DIR.resolve(name+".new");
            Files.writeString(tmp,value);
            Files.move(tmp,DIR.resolve(name),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } catch(IOException e) { throw new RuntimeException(e); }
    }
    // Both clients must have the real blocks and must be out of the receiving screen before
    // the measured drop. Placing a new platform and immediately teleporting into it tests
    // a chunk/pose race, not ordinary walking on a known surface.
    record Runway(BlockPos base, Direction normal, Direction ahead, Direction side) {
        String encode(){return base.getX()+" "+base.getY()+" "+base.getZ()+" "+normal.getName()+" "+ahead.getName()+" "+side.getName();}
        static Runway decode(String text){
            if(text.isEmpty())return null;
            var f=text.split(" ");
            return new Runway(new BlockPos(Integer.parseInt(f[0]),Integer.parseInt(f[1]),Integer.parseInt(f[2])),
                    Direction.byName(f[3]),Direction.byName(f[4]),Direction.byName(f[5]));
        }
        BlockPos launchPad(){return base.relative(ahead,SNOWBALL?-3:-7);}
        BlockPos observerPad(){return SNOWBALL?base.relative(ahead,-6).relative(side,3):base.relative(side,7);}
        BlockPos sceneMarker(){return base.relative(ahead,-4).relative(side,2);}
        boolean installed(Level l){
            if(SNOWBALL) return l.getBlockState(sceneMarker()).is(Blocks.LIME_CONCRETE)
                    && l.getBlockState(launchPad()).is(Blocks.GREEN_TERRACOTTA)
                    && l.getBlockState(observerPad()).is(Blocks.GREEN_TERRACOTTA);
            return l.getBlockState(base).is(Blocks.LIGHT_GRAY_CONCRETE)
                    && l.getBlockState(base.relative(ahead,-7)).is(Blocks.GREEN_TERRACOTTA)
                    && l.getBlockState(base.relative(side,7)).is(Blocks.LIGHT_GRAY_CONCRETE)
                    && l.getBlockState(base.relative(side,9)).is(Blocks.SEA_LANTERN);
        }
        double height(Player p){
            var foot=new Vector3d(p.getX(),p.getY()+SurfaceWalker.RADIUS,p.getZ());
            if(PLANET){
                var a=PlanetAtlas.near(p);
                if(a==null)return Double.NaN;
                a.body().logicalPose().transformPositionInverse(foot);
            }
            return foot.sub(base.getX()+.5,base.getY()+.5,base.getZ()+.5).dot(axis(normal));
        }
    }
    private static Runway prepared;
    private static ServerSubLevel preparedBody;
    private static boolean started;
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if(!(RUN || SNOWBALL) || started || read("actor-joined").isEmpty() || read("observer-joined").isEmpty()) return;
        var server=event.getServer(); var l=server.overworld();
        var a=server.getPlayerList().getPlayerByName("NadirActor");
        var o=server.getPlayerList().getPlayerByName("NadirObserver");
        if(a==null||o==null)return;
        if(PLANET!=PlanetaryWorld.isSurface(l)) throw new IllegalStateException("Wrong world preset");
        if(prepared!=null){
            if(read("actor-terrain").isEmpty() || read("observer-terrain").isEmpty())return;
            place(l,a,preparedBody,prepared.launchPad(),prepared.normal,axis(prepared.ahead),1.25);
            place(l,o,preparedBody,prepared.observerPad(),prepared.normal,axis(prepared.side).negate(),1.25);
            write("motion-start","ready");started=true;
            return;
        }
        ServerSubLevel body=null; Direction normal=Direction.UP; BlockPos base;
        if(PLANET) {
            var c=SubLevelContainer.getContainer(l);
            if(c==null)return;
            body=Nadir.system(l,c).find(c,Celestial.EARTH);
            if(body==null || body.getMassTracker().isInvalid())return;
            var rotation=body.logicalPose().orientation();
            if (!SNOWBALL && "underside".equals(System.getenv("NADIR_QA_FACE"))) {
                for (var f:Direction.values()) if(rotation.transform(axis(f)).y<rotation.transform(axis(normal)).y) normal=f;
            } else {
                for(var f:new Direction[]{Direction.EAST,Direction.SOUTH})
                    if(Math.abs(rotation.transform(axis(f)).y)<Math.abs(rotation.transform(axis(normal)).y)) normal=f;
            }
            base=body.getPlot().getCenterBlock().relative(normal,Celestial.EARTH.width()/2+12);
        } else base=new BlockPos(0,130,0);
        Direction ahead = normal.getAxis().isVertical()?Direction.SOUTH:Direction.UP;
        Direction side = normal.getAxis()==Direction.Axis.X?Direction.SOUTH:Direction.EAST;
        if(body!=null && Math.abs(body.logicalPose().orientation().transform(axis(side)).y)>Math.abs(body.logicalPose().orientation().transform(axis(ahead)).y)){
            var d=side;side=ahead;ahead=d;
        }
        // A headset-height tunnel is a valid gait test, but a snowball pitched upward
        // can hit its ceiling before the stock thrown-item renderer's age guard expires.
        // Use the real generated plot and remove the potential ceiling only in this
        // explicitly disposable right-click fixture. No projectile pose is ever written.
        int clearance=(SNOWBALL || PLANET && "1".equals(System.getenv("NADIR_QA_THROW_TEST"))) ? 14 : 3;
        for(int u=SNOWBALL?-8:-14;u<=(SNOWBALL?9:14);u++)for(int v=SNOWBALL?-3:-8;v<=(SNOWBALL?5:9);v++){
            var floor=base.relative(ahead,u).relative(side,v);
            var marking=(u&3)!=0 ? Blocks.GREEN_TERRACOTTA : v==-8 || v==9 ? Blocks.SEA_LANTERN : Blocks.LIGHT_GRAY_CONCRETE;
            l.setBlock(floor, marking.defaultBlockState(),3);
            for(int k=1;k<=clearance;k++)if(!l.isEmptyBlock(floor.relative(normal,k))) l.setBlock(floor.relative(normal,k),Blocks.AIR.defaultBlockState(),3);
        }
        prepared=new Runway(base,normal,ahead,side);preparedBody=body;
        if(SNOWBALL) {
            // A brightly lit actual floor marker between the two occupied pads.
            // Looking at it puts a small real surface in the middle of each framebuffer.
            var marker=prepared.sceneMarker();
            for(var d:new Direction[]{ahead,ahead.getOpposite(),side,side.getOpposite()})
                l.setBlock(marker.relative(d),Blocks.SEA_LANTERN.defaultBlockState(),3);
            l.setBlock(marker,Blocks.LIME_CONCRETE.defaultBlockState(),3);
        }
        place(l,a,body,prepared.launchPad(),normal,axis(ahead),3.5);
        place(l,o,body,prepared.observerPad(),normal,axis(side).negate(),3.5);
        write("motion-track",prepared.encode());
        LogUtils.getLogger().info("MOTION runway planet={} face={} ahead={} actor={} observer={}",PLANET,normal,ahead,a.getUUID(),o.getUUID());
    }
    static Vector3d axis(Direction d){return new Vector3d(d.getStepX(),d.getStepY(),d.getStepZ());}
    private static void place(ServerLevel l,ServerPlayer p,ServerSubLevel body,BlockPos floor,Direction normal,Vector3d view,double clearance){
        p.setGameMode(GameType.SURVIVAL);
        p.getFoodData().setFoodLevel(20);
        var foot = new Vector3d(floor.getX()+.5,floor.getY()+.5,floor.getZ()+.5).fma(.5+SurfaceWalker.RADIUS+clearance,axis(normal));
        if(body!=null){
            body.logicalPose().transformPosition(foot);body.logicalPose().orientation().transform(view);
            OrbitalSpace.setOffset(p, Math.rint(OrbitalSpace.global(body,new Vector3d(body.logicalPose().position())).y-body.logicalPose().position().y));
        }
        float yaw=(float)Math.toDegrees(Math.atan2(-view.x,view.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(view.y,Math.hypot(view.x,view.z)));
        p.teleportTo(l, foot.x,foot.y-SurfaceWalker.RADIUS,foot.z,yaw,pitch);
        ((EntityMovementExtension)p).sable$setTrackingSubLevel(body);
        p.setDeltaMovement(Vec3.ZERO);p.setKnownMovement(Vec3.ZERO);p.resetFallDistance();p.hurtMarked=true;
        if(body!=null)PlanetTravel.syncFrame(p);
    }
}
