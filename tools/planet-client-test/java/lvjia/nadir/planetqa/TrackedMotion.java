package lvjia.nadir.planetqa;

import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LivingEntityMovementExtension;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.PlanetAtlas;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.io.BufferedWriter;

/** Independent server observation at packet boundaries; never sets a position, velocity or body. */
@EventBusSubscriber(modid=Nadir.ID)
public final class TrackedMotion {
    private static final boolean RUN="motion".equals(System.getenv("NADIR_QA_CASE")) && "server".equals(System.getenv("NADIR_QA_ROLE"));
    private static BufferedWriter log;
    private static java.util.UUID prior;
    private static Vector3d priorLocal;
    private static Vector3d priorFeet;
    private static String phase="wait";
    private static int rows;
    @SubscribeEvent public static void tick(ServerTickEvent.Post e) throws IOException {
        if(!RUN || rows>=4000)return;
        var p=e.getServer().getPlayerList().getPlayerByName("NadirActor");
        var s=p==null?null:PlanetAtlas.near(p);
        if(s==null) {prior=null;return;}
        var path=Path.of(System.getenv("NADIR_QA_DIR"));
        if(log==null) {
            log=Files.newBufferedWriter(path.resolve("server-motion.csv"));
            log.write("tick,phase,grounded,face,full_d,known_v,plot_relative_v,point_carry_v,eye_lastPose_v,known_minus_plot,known_minus_plot_carry,serverDelta_v,inherited_v\n");
        }
        var pos=p.position(); var eye=p.getEyePosition(); var k=p.getKnownMovement(); var d=p.getDeltaMovement();
        var feet=new Vector3d(pos.x,pos.y,pos.z); var tangent=new Vector3d(s.local());
        var body=s.body(); var pose=body.logicalPose();
        var known=new Vector3d(k.x,k.y,k.z);var worldEye=new Vector3d(eye.x,eye.y,eye.z);
        var eyeLocal=pose.transformPositionInverse(new Vector3d(worldEye));
        var atLast=body.lastPose().transformPosition(eyeLocal);var eyeCarry=new Vector3d(worldEye).sub(atLast);
        int tick=e.getServer().getTickCount();
        if(tick%5==0 && Files.exists(path.resolve("motion-stage"))) phase=Files.readString(path.resolve("motion-stage")).trim();
        if(body.getUniqueId().equals(prior)){
            var full=new Vector3d(feet).sub(priorFeet);
            var local=pose.orientation().transform(new Vector3d(tangent).sub(priorLocal));
            var carry=new Vector3d(full).sub(local);
            var inherited=((LivingEntityMovementExtension)p).sable$getInheritedVelocity();
            log.write(tick+","+phase+","+p.onGround()+","+PlanetAtlas.normal(tangent)+","+full.length()+","+known.length()+","+
                local.length()+","+carry.length()+","+eyeCarry.length()+","+known.distance(local)+","+known.distance(full)+","+d.length()+","+
                (inherited==null?0:inherited.length())+"\n");
            rows++;
            if(rows%10==0)log.flush();
        }
        prior=body.getUniqueId();priorLocal=tangent;priorFeet=feet;
    }
}
