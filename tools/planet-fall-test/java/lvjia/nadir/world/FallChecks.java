package lvjia.nadir.world;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.UUID;

/** Real ServerPlayers, packet handling, damage and health; no logged-in test account is needed. */
@EventBusSubscriber(modid = Nadir.ID)
public final class FallChecks {
    private static final GameProfile PROFILE = new GameProfile(UUID.fromString("9b19aeac-0a3d-448c-9813-9718594638e3"), "falltest");
    private static final class Pilot extends ServerPlayer {
        float distance;
        float multiplier;
        int teleportId = -1;
        Pilot(ServerLevel level) {
            super(level.getServer(), level, PROFILE, ClientInformation.createDefault());
            // Borrow only a loopback-less connection. Mechanics and health run on an ordinary ServerPlayer.
            var network = new FakePlayer(level, PROFILE).connection.getConnection();
            connection = new ServerGamePacketListenerImpl(level.getServer(), network, this,
                    CommonListenerCookie.createInitial(PROFILE, false)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundPlayerPositionPacket pos) teleportId = pos.getId();
                }
            };
        }
        @Override public boolean causeFallDamage(float d, float m, DamageSource source) {
            distance = d; multiplier = m;
            return super.causeFallDamage(d, m, source);
        }
    }
    private static Vector3d world(ServerSubLevel body, BlockPos pad, SurfaceFrame f, double height, double walk) {
        var n = f.up; var s = f.south;
        var v = new Vector3d(pad.getX()+.5, pad.getY()+.5, pad.getZ()+.5)
                .add(n.getStepX()*(.5+SurfaceWalker.RADIUS+height), n.getStepY()*(.5+SurfaceWalker.RADIUS+height), n.getStepZ()*(.5+SurfaceWalker.RADIUS+height))
                .add(s.getStepX()*walk,s.getStepY()*walk,s.getStepZ()*walk);
        body.logicalPose().transformPosition(v);
        return v.sub(0,SurfaceWalker.RADIUS,0);
    }
    private static final double DROP = 6.75; // off the integer damage boundary
    private static int total, ok;

    private static void lane(ServerLevel level, Pilot p, ServerSubLevel body, SurfaceFrame f, Block padType, boolean tangent, boolean water, boolean flying) {
        var pad = body.getPlot().getCenterBlock().relative(f.up, Celestial.EARTH.width()/2+9);
        for (int i=-1;i<=9;i++) for (int j=-2;j<=2;j++) for (int h=0;h<=10;h++) {
            var at = pad.relative(f.south,i).relative(f.east,j).relative(f.up,h);
            level.setBlock(at,(h==0?padType:Blocks.AIR).defaultBlockState(),18);
        }
        if (water) level.setBlock(pad.relative(f.up),Blocks.WATER.defaultBlockState(),18);
        if (flying) {
            p.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
            p.getAbilities().flying=true;
        }
        // Slight gap keeps vanilla's upright server box from clipping the radial pad; the
        // true foot sphere's support is within .02 at the final accepted ground packet.
        var begin=world(body,pad,f,tangent?.012:DROP+.012,tangent?DROP:0);
        p.setPos(begin.x,begin.y,begin.z);
        p.resetFallDistance(); p.setOnGround(false);
        p.distance=0; p.multiplier=0;
        var s=SurfaceWalker.surface(p);
        if(s==null || s.body()!=body) throw new IllegalStateException("No tracked test planet " + f);
        boolean accepted=true;
        for(int i=0;i<=8;i++) {
            double rem = Math.max(0,DROP-i);
            // A tiny outward sphere correction in the final contact packet must not cancel
            // damage; vanilla processes the landing before its upward-motion reset.
            var v = world(body,pad,f,(i==8?.016:.012)+(tangent?0:rem),tangent?rem:0);
            accepted &= send(p, body, v, i==8);
        }
        boolean match = accepted && (flying || (tangent || water) ? (flying || p.distance<.05) : Math.abs(p.distance-DROP)<.05 &&
                Math.abs(p.multiplier-(padType==Blocks.HAY_BLOCK?.2:1))<.01)
                && Math.abs(p.getHealth()-((tangent||water||flying)?20:padType==Blocks.HAY_BLOCK?19:16))<.01;
        total++; if (match) ok++;
        LogUtils.getLogger().info("FALL_LANE {} {} {} accepted={} distance={} multiplier={} hp={} {}",f,padType,
                flying?"creative flight":water?"into water":tangent?"tangent":"drop",accepted,p.distance,p.multiplier,p.getHealth(),match?"OK":"MISMATCH");
    }

    private static boolean send(Pilot p, ServerSubLevel body, Vector3d v, boolean grounded) {
        var level = p.serverLevel();
        var cell=BlockPos.containing(v.x,v.y,v.z);
        for (int x : new int[]{cell.getX()-2,cell.getX()+2}) {
            for (int z : new int[]{cell.getZ()-2,cell.getZ()+2}) level.getChunk(x>>4,z>>4);
        }
        p.setLastSectionPos(SectionPos.of(cell)); // no streaming tickets for unregistered fixtures
        // Sable's tracked client sends plot-space; its shipping packet decoder projects it.
        var wire=body==null? v:body.logicalPose().transformPositionInverse(new Vector3d(v));
        p.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(wire.x,wire.y,wire.z,grounded));
        if(p.touchingUnloadedChunk()) throw new IllegalStateException("Unloaded test foot " + cell);
        return v.distanceSquared(p.getX(),p.getY(),p.getZ())<.0004;
    }

    private static int controls;
    private static void ordinary(ServerLevel level, Block floor) {
        var p = new Pilot(level);
        var pad = new BlockPos(8,100,8);
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) for (int y=0;y<=10;y++)
            level.setBlock(pad.offset(x,y,z),(y==0?floor:Blocks.AIR).defaultBlockState(),18);
        p.setPos(8.5,101+DROP,8.5);
        boolean accepted=true;
        for (int i=0;i<=8;i++) accepted &= send(p,null,new Vector3d(8.5,101+Math.max(0,DROP-i),8.5),i==8);
        boolean match=accepted && Math.abs(p.distance-DROP)<.05 && Math.abs(p.multiplier-(floor==Blocks.HAY_BLOCK?.2:1))<.01
                && Math.abs(p.getHealth()-(floor==Blocks.HAY_BLOCK?19:16))<.01;
        total++; if(match) { ok++; controls++; }
        LogUtils.getLogger().info("FALL_LANE nether {} accepted={} distance={} multiplier={} hp={} {}",floor,accepted,p.distance,p.multiplier,p.getHealth(),match?"OK":"MISMATCH");
    }

    private static Pilot passenger;
    private static ServerSubLevel earth;
    private static BlockPos movingPad;
    private static final SurfaceFrame movingFace=SurfaceFrame.FRONT;
    private static int start;
    private static Vector3d initial;
    private static boolean carried=true;

    @SubscribeEvent public static void tick(ServerTickEvent.Post e) {
        var server=e.getServer(); int t=server.getTickCount();
        if(t<30) return;
        var level=server.overworld();
        if(start==0) {
            start=t;
            var c=SubLevelContainer.getContainer(level); var system=Nadir.system(level,c);
            system.generate(c);
            earth=system.find(c,Celestial.EARTH);
            for(var f:SurfaceFrame.values()) {
                lane(level,new Pilot(level),earth,f,Blocks.STONE,false,false,false);
                lane(level,new Pilot(level),earth,f,Blocks.HAY_BLOCK,false,false,false);
                lane(level,new Pilot(level),earth,f,Blocks.STONE,true,false,false);
            }
            lane(level,new Pilot(level),earth,SurfaceFrame.RIGHT,Blocks.STONE,false,true,false);
            lane(level,new Pilot(level),earth,SurfaceFrame.BOTTOM,Blocks.STONE,false,false,true);
            ordinary(server.getLevel(Level.NETHER),Blocks.STONE);
            ordinary(server.getLevel(Level.NETHER),Blocks.HAY_BLOCK);
            movingPad=earth.getPlot().getCenterBlock().relative(movingFace.up,Celestial.EARTH.width()/2+9);
            passenger=new Pilot(level);
            initial=world(earth,movingPad,movingFace,7.012,0);
            passenger.setPos(initial.x,initial.y,initial.z);
            carried=send(passenger,earth,initial,false);
            server.tickRateManager().requestGameToSprint(65);
        } else if(t-start<=40) {
            var v=world(earth,movingPad,movingFace,7.012,0);
            carried &= send(passenger,earth,v,false);
            if(t-start==40) {
                double worldTravel=initial.distance(v);
                boolean match=carried && worldTravel>.05 && passenger.fallDistance<.005;
                total++; if(match) ok++;
                LogUtils.getLogger().info("FALL_CARRIED accepted={} worldTravel={} fall={} {}",carried,worldTravel,passenger.fallDistance,match?"OK":"MISMATCH");
                var after=world(earth,movingPad,movingFace,.012,0);
                // An actual server teleport/ack, not a big accepted velocity. A subsequent stationary
                // packet must not turn its seven-block displacement into fall damage.
                passenger.connection.teleport(after.x,after.y,after.z,passenger.getYRot(),passenger.getXRot());
                if(passenger.teleportId<0) throw new IllegalStateException("Missing native teleport");
                passenger.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(passenger.teleportId));
                passenger.resetFallDistance();
                passenger.distance=0;
                match=send(passenger,earth,after,false)&&send(passenger,earth,after,true)&&passenger.distance<.005;
                total++; if(match) ok++;
                LogUtils.getLogger().info("FALL_TELEPORT distance={} {}",passenger.distance,match?"OK":"MISMATCH");
                boolean baseline=Boolean.getBoolean("nadir.fall.baseline");
                LogUtils.getLogger().info("{} {}/{}", (baseline?controls==2&&ok<total:ok==total)?(baseline?"FALL_BASELINE":"FALL_PASS"):"FALL_FAIL",ok,total);
                server.halt(false);
            }
        }
    }
}
