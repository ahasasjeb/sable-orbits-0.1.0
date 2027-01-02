package lvjia.nadir.minecartcheck;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.redstone.rail.ControllerRailBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.MinecartFurnace;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** No powered track, spawn velocity or fuel injection. Only the native fuel interaction can start this car. */
final class MinecartFurnaceCases {
    private final NativeMinecarts.Lane a;
    private MinecartFurnace motor;
    private AbstractMinecart seat;
    private ExternalCart external;
    private AbstractMinecart onCreateRail;
    private boolean foreignRailOK=true;
    private Vec3 controllerStart;
    // Stronger than a mock: a live custom subtype that even reuses the stock registry entry.
    // Both rail and off-rail paths must leave control with its own overrides.
    private static final class ExternalCart extends Minecart {
        int controllerCalls;
        ExternalCart(ServerLevel level,Vec3 p) { super(level,p.x,p.y,p.z); }
        @Override protected void moveAlongTrack(BlockPos pos, BlockState state) {controllerCalls++;super.moveAlongTrack(pos,state);}
        @Override protected void comeOffTrack() {controllerCalls++;super.comeOffTrack();}
    }
    private ServerPlayer actor;
    private Vec3 start;
    private int fireFuel=-1, fireTick=-1;
    private boolean layout,accepted,ateCoal,turned,seatOK,landOK;
    private double cold,forward,across,endSpeed,aimError=100,eyeError=100,landError=100;
    MinecartFurnaceCases(NativeMinecarts.Lane a) {this.a=a;}

    void begin() {
        for(int z=2;z<=6;z++) rail(-5,z);
        for(int x=-4;x<=0;x++) rail(x,6);
        a.set(1,0,6,Blocks.STONE);a.set(1,1,6,Blocks.STONE);
        layout=a.shape(-5,0,2)==RailShape.NORTH_SOUTH && a.shape(-5,0,6)==RailShape.NORTH_EAST;
        motor=(MinecartFurnace)a.spawn(a.p(-5,0,2),Items.FURNACE_MINECART);
        start=motor.position();
        // Create a different simulated server player per lane; a single player cannot ride six carts at once.
        var id=UUID.nameUUIDFromBytes(("nadir-cart-"+a.label).getBytes(StandardCharsets.UTF_8));
        var profile=new GameProfile(id,"RailTester");
        // FakePlayer itself hard-rejects all mounts. Borrow only its no-socket connection
        // for a real ServerPlayer: no vehicle, camera, position or collision overrides.
        actor=new ServerPlayer(a.l.getServer(),a.l,profile,ClientInformation.createDefault());
        var network=new FakePlayer(a.l,profile).connection.getConnection();
        actor.connection=new ServerGamePacketListenerImpl(a.l.getServer(),network,actor,CommonListenerCookie.createInitial(profile,false)){
            @Override public void send(Packet<?> packet) {}
        };
        actor.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        // The +east cell is the only supported standing exit. All seven alternatives really have walls.
        for(int x=-3;x<=-1;x++) for(int z=-1;z<=1;z++) {
            a.set(x,-1,z,Blocks.STONE);
            boolean blocked=!(x==-2 && z==0) && !(x==-1 && z==0);
            a.set(x,0,z,blocked?Blocks.STONE:Blocks.AIR);a.set(x,1,z,blocked?Blocks.STONE:Blocks.AIR);
        }
        NativeMinecarts.use(a.l,a.p(-2,-1,0),a.f.up,Items.RAIL);
        seat=a.spawn(a.p(-2,0,0),Items.MINECART);
    }
    private void rail(int x,int z) {
        a.set(x,-1,z,Blocks.STONE);NativeMinecarts.use(a.l,a.p(x,-1,z),a.f.up,Items.RAIL);
    }
    private Vec3 physical(Vec3 plot) {return a.body!=null?a.physical(plot):plot;}
    private int fuel() {return motor.saveWithoutId(new CompoundTag()).getShort("Fuel");}

    void sample(int age) {
        if(motor==null || motor.isRemoved())return;
        if(age<=7)cold=Math.max(cold,motor.position().distanceTo(start));
        if(age==7) {
            // A real survival coal stack, physically two and a quarter blocks behind the car.
            actor.setPos(physical(start.add(a.f.rotate(0,0,-2.25))));
            var coal=new ItemStack(Items.COAL,2);
            actor.setItemInHand(InteractionHand.MAIN_HAND,coal);
            accepted=actor.interactOn(motor,InteractionHand.MAIN_HAND).consumesAction();
            ateCoal=coal.getCount()==1;
            aimError=Math.hypot(motor.xPush,motor.zPush-2.25);
            fireTick=motor.tickCount;fireFuel=fuel();
        }
        var motion=motor.position().subtract(start);
        forward=Math.max(forward,NativeMinecarts.dot(motion,a.f.south));
        across=Math.max(across,NativeMinecarts.dot(motion,a.f.east));
        if(across>1 && Math.abs(NativeMinecarts.dot(motion,a.f.south)-4)<.12 && Math.abs(motor.zPush)<.1)turned=true;
        endSpeed=motor.isRemoved()?100:Math.abs(NativeMinecarts.dot(motor.getDeltaMovement(),a.f.east));
        if(age==75) {
            rail(-7,8);
            var p=Vec3.atCenterOf(a.p(-7,0,8)).add(a.f.rotate(0,-.4375,0));
            external=new ExternalCart(a.l,p);
            a.l.addFreshEntity(external);
        }
        if(age==90 && (a.body==null || a.f==lvjia.nadir.world.SurfaceFrame.TOP)) {
            // Create's real controller (not a powered vanilla rail) owns this velocity.
            for(int x=-1;x<=3;x++) {
                a.set(x,-1,8,Blocks.REDSTONE_BLOCK);
                a.l.setBlock(a.p(x,0,8), AllBlocks.CONTROLLER_RAIL.getDefaultState()
                        .setValue(ControllerRailBlock.SHAPE,RailShape.EAST_WEST)
                        .setValue(ControllerRailBlock.POWER,15),18);
            }
            onCreateRail=a.spawn(a.p(1,0,8),Items.MINECART);
            controllerStart=onCreateRail.position();
            foreignRailOK=notClaimed(onCreateRail,controllerStart);
        }
        if(age==94 && onCreateRail!=null) {
            var d=onCreateRail.position().subtract(controllerStart);
            foreignRailOK &= onCreateRail.isOnRails() && Math.abs(d.x)>.1 && Math.abs(d.y)<.02 && Math.abs(d.z)<.02;
            LogUtils.getLogger().info("CART_CREATE {} onRail={} nativeEastWest={} pass={}",a.label,onCreateRail.isOnRails(),d,foreignRailOK);
        }
        if(age==18) {
            actor.setPos(physical(seat.position().add(a.f.rotate(1,0,0))));
            actor.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            var result=actor.interactOn(seat,InteractionHand.MAIN_HAND);
            boolean mounted=result.consumesAction() && actor.getVehicle()==seat;
            if(!mounted)LogUtils.getLogger().warn("CART_BOARD {} result={} vehicle={} occupants={}",a.label,result,actor.getVehicle(),seat.getPassengers().size());
            if(mounted) {
                seat.positionRider(actor); // Same final method called by rideTick, including Sable's kick at RETURN.
                var offset=seat.getPassengerRidingPosition(actor).subtract(seat.position()).subtract(actor.getVehicleAttachmentPoint(seat));
                var eye=seat.position().add(a.f.rotate(offset.x,offset.y+actor.getEyeHeight(),offset.z));
                eyeError=actor.getEyePosition().distanceTo(physical(eye));
                seatOK=eyeError<.004;
                actor.stopRiding();
                var floor=Vec3.atCenterOf(a.p(-1,0,0)).add(a.f.rotate(0,-.5,0));
                // Convert the player's world-Y foot reference back to the rounded-foot point.
                var got=a.body==null?actor.position():actor.position().add(0,SurfaceWalker.RADIUS,0);
                var want=physical(floor.add(a.f.rotate(0,a.body==null?0:SurfaceWalker.RADIUS,0)));
                landError=got.distanceTo(want);
                landOK=!actor.isPassenger() && landError<.07;
            }
        }
    }
    // The identical test sources must also compile on main, prior to the new chart class.
    // Runtime movement on the real Create rails is independently measured above in both versions.
    private static boolean notClaimed(AbstractMinecart cart,Vec3 p) {
        try {
            var hooks=Class.forName("lvjia.nadir.world.rail.PlanetCartTrack");
            return hooks.getMethod("frame",AbstractMinecart.class).invoke(null,cart)==null
                    && hooks.getMethod("at",AbstractMinecart.class,Vec3.class).invoke(null,cart,p)==null;
        } catch(ClassNotFoundException e) {
            if(Boolean.getBoolean("nadir.minecart.baseline"))return true;
            throw new AssertionError("Candidate must contain the rail hooks",e);
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    boolean evaluate() {
        int burned=fireFuel<0?-1:fireFuel-fuel();
        boolean customController=external!=null && external.controllerCalls>=5;
        double configured=motor.getDragAir();
        motor.setDragAir(.83); // a modded value via the native NeoForge setter, not a new default
        boolean drag=Math.abs(configured-.95)<1e-5 && Math.abs(motor.getDragAir()-.83)<1e-5;
        motor.setDragAir(configured);
        if(a.body==null || a.f==lvjia.nadir.world.SurfaceFrame.TOP) {
            // An unretained stock cart away from the planet: planetary vacuum still coasts, the Nether does not.
            // This is a direct native API probe, not an entity/chunk ticket or a claim of a flight there.
            var away=new Minecart(a.l,16521,192,16817);
            away.setDragAir(.83);
            drag &= Math.abs(away.getDragAir()-(a.body==null?.83:1))<1e-5;
        }
        boolean ok=customController && foreignRailOK && drag && layout && !motor.isRemoved() && accepted && ateCoal && cold<.001 && aimError<.005
                && fireFuel==3600 && burned==motor.tickCount-fireTick && burned>=105
                && forward>=3.8 && across>=4 && turned && seatOK && landOK;
        LogUtils.getLogger().info(String.format(Locale.ROOT,
                "CART_MOTOR %s layout=%s used=%s coal=%s cold=%.4f pushError=%.4f fuel=%d burned=%d forward=%.3f across=%.3f turned=%s endSpeed=%.3f eyeError=%.5f safeExitError=%.5f customController=%s foreignRail=%s localDrag=%s %s",
                a.label,layout,accepted,ateCoal,cold,aimError,fireFuel,burned,forward,across,turned,endSpeed,eyeError,landError,customController,onCreateRail!=null?Boolean.toString(foreignRailOK):"n/a",drag,ok?"PASS":"FAIL"));
        return ok;
    }
    void clean() {
        if(actor!=null && actor.isPassenger())actor.stopRiding();
        if(motor!=null)motor.discard();if(seat!=null)seat.discard();if(external!=null)external.discard();if(onCreateRail!=null)onCreateRail.discard();
    }
}
