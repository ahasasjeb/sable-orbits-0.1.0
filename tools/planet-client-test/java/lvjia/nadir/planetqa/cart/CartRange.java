package lvjia.nadir.planetqa.cart;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetTravel;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import java.nio.file.*;

/** A loopback, disposable loop: the server builds a real redstone-operated straight railway;
 * one client right-clicks a stationary stock cart, both observe its trip, the rider presses Shift. */
@EventBusSubscriber(modid=Nadir.ID)
public final class CartRange {
    static final boolean RUN="minecart".equals(System.getenv("NADIR_QA_CASE"));
    static final boolean PLANET="planetary".equals(System.getenv("NADIR_QA_WORLD"));
    static final Path DIR=Path.of(System.getenv().getOrDefault("NADIR_QA_DIR","."));
    static final SurfaceFrame FACE=!PLANET?SurfaceFrame.TOP:"underside".equals(System.getenv("NADIR_QA_FACE"))?SurfaceFrame.BOTTOM:SurfaceFrame.RIGHT;
    static String read(String file) {
        try { return Files.readString(DIR.resolve(file)).trim(); } catch(java.io.IOException ignored) { return ""; }
    }
    static void write(String file,String msg) {
        try { var path=DIR.resolve(file+".tmp"); Files.writeString(path,msg); Files.move(path,DIR.resolve(file),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
        catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    static Vec3 axis(Direction dir) {return Vec3.atLowerCornerOf(dir.getNormal());}
    static Vec3 outward(){return axis(FACE.up);}
    static Vec3 forward(){return axis(FACE.south);}
    static BlockPos origin;
    static BlockPos site(int column,int height,int along){return FACE.offset(origin,column,height,along);}
    private static Minecart cart;
    private static ServerSubLevel host;
    private static boolean placed,positioned,powered,stopped,done,repositionedObserver;
    private static int gate,ticks;
    private static double farthest;
    private static Vec3 start;

    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        if(!RUN || done || !"server".equals(System.getenv("NADIR_QA_ROLE")))return;
        var server=e.getServer();var l=server.overworld();
        var a=server.getPlayerList().getPlayerByName("NadirActor");var o=server.getPlayerList().getPlayerByName("NadirObserver");
        try {
            if(origin==null){
                if(PLANET) {
                    var c=SubLevelContainer.getContainer(l);
                    if(c==null)return;
                    host=Nadir.system(l,c).find(c,Celestial.EARTH);
                    if(host==null || host.getMassTracker().isInvalid())return;
                    origin=host.getPlot().getCenterBlock().relative(FACE.up,Celestial.EARTH.width()/2+12);
                } else origin=new BlockPos(0,130,0);
                // Keep the measured launch, standby flank and braking stretch in one real mesh
                // section. A boundary through the lane would test unrelated remote chunk warmup.
                for(int distance=0;distance<=8;distance++){
                    boolean found=false;
                    for(int sign:new int[]{1,-1}){
                        var probe=origin.relative(FACE.south,distance*sign);
                        if(SectionPos.of(probe.relative(FACE.south,-5)).equals(SectionPos.of(probe.relative(FACE.south,10)))){
                            origin=probe;found=true;break;
                        }
                    }
                    if(found)break;
                }
                for(int x=-4;x<=7;x++)for(int z=-8;z<=13;z++){
                    l.setBlockAndUpdate(site(x,0,z),((x+z)%4==0?Blocks.SEA_LANTERN:Blocks.LIGHT_GRAY_CONCRETE).defaultBlockState());
                    for(int h=1;h<=6;h++) if(!l.getBlockState(site(x,h,z)).isAir())l.setBlockAndUpdate(site(x,h,z),Blocks.AIR.defaultBlockState());
                }
                for(int z=-4;z<=10;z++)l.setBlockAndUpdate(site(0,1,z),Blocks.POWERED_RAIL.defaultBlockState().setValue(PoweredRailBlock.SHAPE,RailShape.NORTH_SOUTH));
                l.setBlockAndUpdate(site(0,1,-5),Blocks.GOLD_BLOCK.defaultBlockState());
                l.setBlockAndUpdate(site(0,1,11),Blocks.GOLD_BLOCK.defaultBlockState());
                write("minecart-range",origin.getX()+" "+origin.getY()+" "+origin.getZ());
                return;
            }
            // The plot/rails already exist in the initial chunk payload. Do not mutate the
            // players' world while the second window is still on its first login screen.
            if(a==null || o==null || read("actor-world").isEmpty() || read("observer-world").isEmpty())return;
            if(!placed){place(a,site(-2,0,-4));place(o,site(2,0,1));placed=true;write("minecart-scout-start","two real interactive sessions; prebuilt track");return;}
            if(server.getTickCount()%80==0 && cart==null)write("server-preflight","positions="+a.position()+"/"+o.position()+" ground="+a.onGround()+"/"+o.onGround()+" rail="+l.getBlockState(site(0,1,-4))+" host="+(host!=null));
            if(!positioned) {
                // A missing/delayed plot can let a newly teleported player fall through before
                // its chunks arrive. Reset both starts once, AFTER observing those real blocks.
                if(read("actor-blocks").isEmpty() || read("observer-blocks").isEmpty())return;
                place(a,site(-2,0,-4));place(o,site(2,0,1));positioned=true;write("minecart-positioned","both client floor states received before measured landing");return;
            }
            if(cart==null){
                if(read("actor-platform").isEmpty() || read("observer-platform").isEmpty())return;
                var p=site(0,1,-4);
                // Stock item placement API; player mounting below uses the real actor's ordinary use key.
                a.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MINECART));
                var hit=new BlockHitResult(Vec3.atCenterOf(p),FACE.up,p,false);
                var result=a.getMainHandItem().useOn(new UseOnContext(a,InteractionHand.MAIN_HAND,hit));
                var list=l.getEntitiesOfClass(Minecart.class,new AABB(p).inflate(2));
                if(!result.consumesAction() || list.size()!=1)throw new IllegalStateException("stock item: "+result+" observed "+list.size()+" carts near "+p);
                cart=list.getFirst();start=cart.position();gate=server.getTickCount();write("minecart-uuid",cart.getStringUUID());return;
            }
            ticks=server.getTickCount()-gate;
            farthest=Math.max(farthest,cart.position().subtract(start).dot(forward()));
            if(ticks%100==0)write("minecart-server-progress","ticks="+ticks+" cart="+cart.position()+" rawSeat="+a.position()+" passenger="+cart.hasPassenger(a)+" maxTravel="+farthest);
            if(!powered && !repositionedObserver && ticks>330 && cart.hasPassenger(a) && read("observer-mounted").isEmpty()) {
                place(o,site(-2,0,-4));repositionedObserver=true;
                write("observer-second-view","real spectator relocated to the now-vacant boarding pad; no mesh or draw generated by the fixture");
            }
            if(!powered && !read("actor-mounted").isEmpty() && !read("observer-mounted").isEmpty()) {
                if(!cart.hasPassenger(a))throw new IllegalStateException("client claims did not correspond to server passenger");
                l.setBlockAndUpdate(site(0,0,-4),Blocks.REDSTONE_BLOCK.defaultBlockState());powered=true;gate=server.getTickCount();
                write("minecart-power","server switched backing redstone on; no artificial velocity");
            }
            if(powered && !stopped && farthest>4 && cart.getDeltaMovement().length()<.008) {
                stopped=true;write("minecart-braked","server travel="+farthest+" blocks; speed="+cart.getDeltaMovement().length());
            }
            if(stopped && !cart.hasPassenger(a) && !read("actor-left").isEmpty() && !read("observer-left").isEmpty()) {
                var land=a.position().add(0,.3,0);
                if(host!=null)land=host.logicalPose().transformPositionInverse(land);
                double gap=land.distanceTo(cart.position());double h=land.subtract(Vec3.atCenterOf(origin)).dot(outward());
                boolean valid=a.onGround() && gap<3 && Math.abs(h-.8)<.1;
                if(!valid && ticks<1100)return;
                done=true;
                boolean passed=valid && read("actor-proof").startsWith("PASS") && read("observer-proof").startsWith("PASS");
                write("qa-result.txt",(passed?"PASS ":"FAIL ")+"MINECART "+FACE+" "+cart.getUUID()+" server travel="+farthest+" grounded dismount distance="+gap+" height="+h+
                        " actor: "+read("actor-proof")+"; observer: "+read("observer-proof"));
            }
            if(!done && ticks>2300){done=true;write("qa-result.txt","FAIL minecart server deadline: "+read("minecart-server-progress")+" actor "+read("actor-progress")+" observer "+read("observer-progress"));}
        } catch(Throwable error){done=true;error.printStackTrace();write("qa-result.txt","FAIL minecart fixture: "+error);}
    }
    private static void place(ServerPlayer p,BlockPos pad){
        p.setGameMode(GameType.SURVIVAL);p.getFoodData().setFoodLevel(20);
        var s=Vec3.atCenterOf(pad).add(outward().scale(1.1));
        var w=host==null?s:host.logicalPose().transformPosition(s);
        if(host!=null)OrbitalSpace.setOffset(p,Math.rint(OrbitalSpace.global(host,new Vector3d(host.logicalPose().position())).y-host.logicalPose().position().y));
        p.teleportTo(p.serverLevel(),w.x,w.y-.3,w.z,0,0);
        ((EntityMovementExtension)p).sable$setTrackingSubLevel(host);p.setDeltaMovement(Vec3.ZERO);p.setKnownMovement(Vec3.ZERO);p.resetFallDistance();p.hurtMarked=true;
        if(host!=null)PlanetTravel.syncFrame(p);
    }
}
