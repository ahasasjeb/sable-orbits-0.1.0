package lvjia.nadir.planetqa;

import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/** A stock item, a stock client use-item input and two real peers. Never touches the gait scoring phase. */
@EventBusSubscriber(modid=Nadir.ID)
public final class SnowballInputServer {
    static final boolean ENABLED="1".equals(System.getenv("NADIR_QA_THROW_TEST"));
    static final boolean STANDALONE="snowball".equals(System.getenv("NADIR_QA_CASE"));
    static final boolean PLANET="planetary".equals(System.getenv("NADIR_QA_WORLD"));
    static final Path DIR=Path.of(System.getenv().getOrDefault("NADIR_QA_DIR","."));
    private static int armed=-1;
    private static boolean done;
    private static Snowball measured;
    static String read(String name) throws IOException {
        var file=DIR.resolve(name);
        return Files.isRegularFile(file)?Files.readString(file).strip():"";
    }
    static void write(String name,String value) throws IOException {
        var tmp=DIR.resolve(name+".part");
        Files.writeString(tmp,value);
        Files.move(tmp,DIR.resolve(name),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) throws IOException {
        if(!ENABLED || done || !"server".equals(System.getenv("NADIR_QA_ROLE")))return;
        var server=e.getServer();
        if(armed>=0) {
            if(server.getTickCount()-armed>(STANDALONE && PLANET?3800:360)){done=true;write("snowball-launch.txt","FAIL stock client did not release its snowball");}
            return;
        }
        // Both genuine scene gates must pass in the standalone case. The
        // original combined case still waits for every gait assertion.
        if(STANDALONE) {
            if(!read("snowball-actor-scene.txt").startsWith("PASS") || !read("snowball-observer-scene.txt").startsWith("PASS"))return;
        } else if(!read("qa-result.txt").startsWith("PASS"))return;
        var p=server.getPlayerList().getPlayerByName("NadirActor");
        if(p==null || !p.onGround() || (SurfaceWalker.surface(p)!=null)!=PLANET)return;
        if(STANDALONE) {
            var observer=server.getPlayerList().getPlayerByName("NadirObserver");
            if(observer==null || observer.level()!=p.level() || !observer.onGround() || p.distanceToSqr(observer)>100)return;
            var ap=SurfaceWalker.surface(p);var op=SurfaceWalker.surface(observer);
            if(PLANET && (ap==null || op==null || ap.body()!=op.body()))return;
        }
        p.getInventory().setItem(p.getInventory().selected,new ItemStack(Items.SNOWBALL));
        p.inventoryMenu.broadcastChanges();
        armed=server.getTickCount();write("snowball-armed.txt","armed");
    }
    @SubscribeEvent public static void joined(EntityJoinLevelEvent e) throws IOException {
        if(!ENABLED || done || armed<0 || e.getLevel().isClientSide() || !(e.getEntity() instanceof Snowball ball)
                || !(ball.getOwner() instanceof ServerPlayer p) || !p.getGameProfile().getName().equals("NadirActor"))return;
        measured=ball;
        var s=PlanetAtlas.near(p);
        if((s!=null)!=PLANET){done=true;write("snowball-launch.txt","FAIL player surface did not match requested world");return;}
        var u=s==null?new org.joml.Vector3d(0,1,0):s.worldUp();
        var up=new Vec3(u.x,u.y,u.z);
        var expected=p.getEyePosition().subtract(up.scale(.1f));
        var point=ball.position();
        var carry=Vec3.ZERO;
        if(s!=null){
            var local=s.body().logicalPose().transformPositionInverse(point);
            carry=point.subtract(s.body().lastPose().transformPosition(local));
        }
        var k=p.getKnownMovement();
        if(p.onGround())k=k.subtract(up.scale(k.dot(up)));
        var residual=ball.getDeltaMovement().subtract(k).subtract(carry);
        double error=point.distanceTo(expected), speed=residual.length(), alignment=residual.normalize().dot(p.getLookAngle());
        // Verify the actual stock shot has a clear near-field path in the measured plot,
        // not just in a neighboring empty physical-world column.
        double clear=0;
        for(double r=.25;r<=10;r+=.25) {
            var v=point.add(residual.normalize().scale(r));
            var site=net.minecraft.core.BlockPos.containing(s==null?v:s.body().logicalPose().transformPositionInverse(v));
            var state=p.level().getBlockState(site);
            if(!state.getCollisionShape(p.level(),site).isEmpty())break;
            clear=r;
        }
        // Vanilla snowballs have 1.5 blocks/tick release speed and use vanilla random spread.
        boolean ok=error<.002 && speed>1.42 && speed<1.58 && alignment>.995 && carry.length()<1 && clear>=10;
        write("snowball-id.txt",ball.getUUID().toString());
        write("snowball-launch.txt",String.format(Locale.ROOT,"%s server: ordinary right-click snowball, eye error=%.6f, carrier=%.6f, relative speed=%.6f, look dot=%.6f, verified clear plot/world ray=%.2f",ok?"PASS":"FAIL",error,carry.length(),speed,alignment,clear));
        done=true;
    }

    @SubscribeEvent public static void impact(net.neoforged.neoforge.event.entity.ProjectileImpactEvent e) throws IOException {
        if(!ENABLED || measured==null || e.getProjectile()!=measured)return;
        var hit=e.getRayTraceResult();
        write("snowball-impact.txt","Actual impact at age "+measured.tickCount+" "+hit.getType()+" "+hit.getLocation());
    }
}
