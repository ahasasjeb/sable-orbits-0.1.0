package lvjia.nadir.world;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.UUID;

/** Dedicated native probe. Fake only the local-player identity so Player.travel uses
 * the real client walker inside this server; terrain, shapes, fall state, and inputs are real. */
@EventBusSubscriber(modid = Nadir.ID)
public final class LadderChecks {
    private static final class Walker extends FakePlayer {
        Walker(ServerLevel level) {
            super(level, new GameProfile(UUID.randomUUID(), "ladder_probe"));
            gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
            setSpeed(.1f);
        }
        @Override public boolean isLocalPlayer() { return true; }
    }
    private static boolean place(ServerLevel level, BlockPos support, Direction normal) {
        var p = FakePlayerFactory.getMinecraft(level);
        var stack = new ItemStack(Items.LADDER);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var click = Vec3.atCenterOf(support).add(Vec3.atLowerCornerOf(normal.getNormal()).scale(.5));
        var ctx = new BlockPlaceContext(p, InteractionHand.MAIN_HAND, stack, new BlockHitResult(click, normal, support, false));
        return ((BlockItem)Items.LADDER).place(ctx).consumesAction();
    }
    private static boolean plate(VoxelShape shape, Direction normal) {
        if (shape.isEmpty()) return false;
        for (var axis : Direction.Axis.values()) {
            boolean thin = normal.getAxis() == axis;
            double min = thin && normal.getAxisDirection() == Direction.AxisDirection.NEGATIVE ? 13./16 : 0;
            double max = thin && normal.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 3./16 : 1;
            if (Math.abs(shape.min(axis)-min)>1e-6 || Math.abs(shape.max(axis)-max)>1e-6) return false;
        }
        return true;
    }
    private static boolean attach(ServerLevel l, SurfaceFrame f, BlockPos pos, Direction normal, boolean wet) {
        for (var d:Direction.values()) l.setBlock(pos.relative(d),Blocks.AIR.defaultBlockState(),18);
        l.setBlock(pos, (wet ? Blocks.WATER : Blocks.AIR).defaultBlockState(), 18);
        var support = pos.relative(normal.getOpposite());
        l.setBlock(support, Blocks.STONE.defaultBlockState(), 18);
        boolean placed = place(l,support,normal);
        var state = l.getBlockState(pos);
        boolean valid = placed && state.is(Blocks.LADDER) && state.canSurvive(l,pos)
                && state.getValue(LadderBlock.FACING) == f.toLocal(normal)
                && state.getValue(LadderBlock.WATERLOGGED) == wet
                && plate(state.getShape(l,pos),normal) && plate(state.getCollisionShape(l,pos),normal)
                && plate(state.getCollisionShape(l,pos,CollisionContext.empty()),normal)
                && !place(l,pos,normal);
        l.removeBlock(support,false);
        valid &= !l.getBlockState(pos).is(Blocks.LADDER);
        if (!valid) LogUtils.getLogger().info("LADDER_ATTACHMENT {} normal={} wet={} placed={} state={}", f,normal,wet,placed,state);
        return valid;
    }
    private static Vector3d dir(Direction d) { return new Vector3d(d.getStepX(),d.getStepY(),d.getStepZ()); }

    private static double lane(ServerLevel l, ServerSubLevel earth, BlockPos base, SurfaceFrame f, String action,
                               double height, double wallDistance, int ticks, boolean withLadder) {
        for (int h=0; h<=9; h++) {
            var pos=base.relative(f.up,h);
            var state = withLadder ? Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH) : Blocks.AIR.defaultBlockState();
            l.setBlock(pos,state,18);
        }
        var p=new Walker(l);
        var up=dir(f.up);
        var normal=dir(f.south);
        var start=new Vector3d(base.getX()+.5,base.getY()+.5,base.getZ()+.5)
                .fma(height-.5+SurfaceWalker.RADIUS,up).fma(wallDistance,normal);
        var world=earth.logicalPose().transformPosition(new Vector3d(start));
        p.setPos(world.x,world.y-SurfaceWalker.RADIUS,world.z);
        var worldLook=earth.logicalPose().orientation().transform(new Vector3d(normal).negate());
        p.setYRot((float)Math.toDegrees(Math.atan2(-worldLook.x,worldLook.z)));
        p.setXRot((float)Math.toDegrees(-Math.asin(Math.clamp(worldLook.y,-1,1))));
        p.setOnGround(height<.01);
        p.setShiftKeyDown(action.equals("hold"));
        p.setJumping(action.equals("jump"));
        if (action.equals("slide") || action.equals("hold")) {
            var inbound=earth.logicalPose().orientation().transform(new Vector3d(up).mul(-.48));
            p.setDeltaMovement(inbound.x,inbound.y,inbound.z);
        }
        if (SurfaceWalker.surface(p)==null) throw new AssertionError("probe did not enter planetary chart "+f);
        if (action.equals("fall")) {
            var cell=p.blockPosition();
            for (int x:new int[]{cell.getX()-2,cell.getX()+2}) for (int z:new int[]{cell.getZ()-2,cell.getZ()+2}) l.getChunk(x>>4,z>>4);
            p.setLastSectionPos(SectionPos.of(cell));
            if(p.touchingUnloadedChunk()) throw new AssertionError("unloaded scene "+f);
            p.fallDistance=7;
            // FakePlayer normally discards move packets. Swap only its listener for
            // the real one with a no-op outbound sink, then let Sable decode the plot position.
            p.connection = new ServerGamePacketListenerImpl(l.getServer(),p.connection.getConnection(),p,
                    CommonListenerCookie.createInitial(p.getGameProfile(),false)) {
                @Override public void send(Packet<?> packet) {}
            };
            var wire=earth.logicalPose().transformPositionInverse(new Vector3d(p.getX(),p.getY(),p.getZ()));
            p.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(wire.x,wire.y,wire.z,false));
            if (!SurfaceFall.of(p).usesLocalAxis()) throw new AssertionError("planetary movement packet not accepted "+f);
            return p.fallDistance;
        }
        var keys=action.equals("press") ? new Vec3(0,0,1) : Vec3.ZERO;
        for (int i=0;i<ticks;i++) p.travel(keys);
        var end=earth.logicalPose().transformPositionInverse(new Vector3d(p.getX(),p.getY()+SurfaceWalker.RADIUS,p.getZ()));
        return end.sub(start).dot(up);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        if(server.getTickCount()!=35) return;
        try {
            var level=server.overworld();
            var container=SubLevelContainer.getContainer(level);
            var system=Nadir.system(level,container);
            system.generate(container);
            var earth=system.find(container,Celestial.EARTH);
            int attachments=0, motion=0, ordinary=0; double topPress=Double.NaN;
            for (var f:SurfaceFrame.values()) {
                var base=earth.getPlot().getCenterBlock().relative(f.up,Celestial.EARTH.width()/2+7);
                if (SurfaceFrame.at(level,base)!=f) throw new AssertionError("bad chart "+f);
                int a=0;
                for(var n:f.sides) for (boolean wet:new boolean[]{false,true})
                    if(attach(level,f,base,n,wet)) a++;
                attachments+=a;
                for(int h=-1;h<=11;h++) for(int e=-1;e<=1;e++) for(int n=-1;n<=1;n++) {
                    var pos=base.relative(f.up,h).relative(f.east,e).relative(f.south,n);
                    level.setBlock(pos,(h<0||n<0 ? Blocks.STONE : Blocks.AIR).defaultBlockState(),18);
                }
                double press=lane(level,earth,base,f,"press",.001,.003,24,true);
                double jump=lane(level,earth,base,f,"jump",1.3,.30,18,true);
                double hold=lane(level,earth,base,f,"hold",3.25,.003,12,true);
                double slide=lane(level,earth,base,f,"slide",3.25,.003,8,true);
                double fall=lane(level,earth,base,f,"fall",3.25,.003,0,true);
                double airFall=lane(level,earth,base,f,"fall",3.25,.003,0,false);
                double wall=lane(level,earth,base,f,"press",.001,.003,24,false);
                boolean ok=press>1.5 && jump>1.2 && Math.abs(hold)<.01 && slide<-.75 && slide>=-1.201
                        && fall==0 && airFall==7 && Math.abs(wall)<.03;
                if(ok) motion++;
                if(f==SurfaceFrame.TOP) topPress=press;
                LogUtils.getLogger().info("LADDER_FACE {} attachment={}/8 press={} jump={} hold={} slide={} fall={} airFall={} wall={} {}",
                        f,a,press,jump,hold,slide,fall,airFall,wall,ok?"OK":"MISMATCH");
            }
            var nether=server.getLevel(Level.NETHER);
            var pos=new BlockPos(8,88,8);
            for(var d:SurfaceFrame.TOP.sides) for(boolean wet:new boolean[]{false,true})
                if(attach(nether,SurfaceFrame.TOP,pos,d,wet)) ordinary++;
            boolean baseline=Boolean.getBoolean("nadir.ladders.baseline");
            boolean pass = ordinary==8 && (baseline ? topPress<.1 && motion<6 && attachments<48 : motion==6 && attachments==48);
            LogUtils.getLogger().info("{} attachments={}/48 movement={}/6 ordinary={}/8",
                    pass?(baseline?"LADDERS_BASELINE":"LADDERS_PASS"):"LADDERS_FAIL",attachments,motion,ordinary);
        } catch (Throwable t) {
            LogUtils.getLogger().error("LADDERS_FAIL fixture exception",t);
        } finally {
            server.halt(false);
        }
    }
}
