package lvjia.nadir.satellite;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

import static lvjia.nadir.satellite.DeepCruiseServer.*;

/** Optional full journey: the generated Earth orbiter is not repositioned, charged or given velocity. */
final class PlutoTransfer {
    private static ServerComputer pc;
    private static int launch=-1, settled;
    private static double original, minCharge=Double.POSITIVE_INFINITY, peak, maxStep;
    private static Vector3d previous;

    static void tick(MinecraftServer server, ServerSubLevelContainer c, SolarSystem solar) {
        var level=c.getLevel();
        int t=server.getTickCount();
        var f=solar.flight;
        if(pc==null) {
            boolean empty = DimensionPhysicsData.of(level).ignoreChunks();
            check(empty == Boolean.getBoolean("nadir.deep.pristineVacuum"), "Wrong static-terrain fixture setting");
            log("DEEP_PLUTO_TERRAIN ignoreChunks=%b",empty);
            solar.generate(c);
            var satellite=solar.find(c,Celestial.SATELLITE);
            check(satellite.getUniqueId().equals(f.id()),"Missing natural Earth orbiter");
            var at=satellite.getPlot().getCenterBlock().south();
            level.setBlockAndUpdate(at,BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced")).defaultBlockState());
            pc=((AbstractComputerBlockEntity)level.getBlockEntity(at)).createServerComputer();
            var script="""
                    local ok,e=pcall(function()
                      assert(orbit.isOnboard() and orbit.panels().automatic and not orbit.power().manufactured)
                      while orbit.power().charge < orbit.power().capacity do sleep(.05) end
                      orbit.fly('rendezvous','pluto')
                      local plan=orbit.plan()
                      assert(plan.cruiseSpeed>100 and plan.cruiseSpeed<=plan.maxCruiseSpeed)
                      os.setComputerLabel('pluto')
                      os.pullEvent('verified_transfer')
                    end)
                    if not ok then os.setComputerLabel('ERROR '..tostring(e):sub(-24)) end
                    """;
            try(var out=pc.createRootMount().openFile("startup.lua",Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING))) {
                var bytes=ByteBuffer.wrap(script.getBytes(StandardCharsets.UTF_8)); while(bytes.hasRemaining()) out.write(bytes);
            } catch (IOException e) { throw new IllegalStateException(e); }
            pc.turnOn();server.tickRateManager().requestGameToSprint(150_000);
            return;
        }
        check(pc.getLabel()==null||!pc.getLabel().startsWith("ERROR"),"Onboard Lua "+pc.getLabel());
        if(!"rendezvous".equals(f.mode())) {check(launch<0&&t<60000,"Lost Pluto guidance");return;}
        var ship=solar.contact(c,f.id());
        var p=body(c,solar,Celestial.PLUTO);
        var sun=body(c,solar,Celestial.SUN);
        double range=ship.center().distance(p.center()),rel=ship.velocity().distance(p.velocity());
        if(launch<0) {
            launch=t;original=range;
            log("DEEP_PLUTO_LAUNCH tick=%d earthDistance=%.4f range=%.5f charge=%.9f mass=%.3f speed=%.6f",
                    t,ship.center().distance(body(c,solar,Celestial.EARTH).center()),range,f.power.charge,ship.mass(),f.speed);
        }
        minCharge=Math.min(minCharge,f.power.charge); peak=Math.max(peak,rel);
        if(previous!=null) maxStep=Math.max(maxStep,previous.distance(ship.center()));
        previous=new Vector3d(ship.center());
        if (t-launch==100 || t-launch==1000 || (t-launch)%2000==0 || range<50 && (t-launch)%100==0) {
            double free;
            try {free=Files.getFileStore(Path.of(".")).getUsableSpace()/(double)(1L<<30);}
            catch(IOException e){ throw new IllegalStateException(e); }
            log("DEEP_PLUTO_STATUS elapsed=%d range=%.4f done=%.6f sunAU=%.7f rel=%.5f charge=%.4f propJ=%.4f freeGiB=%.2f loaded=%d",
                    t-launch,range,1-range/original,ship.center().distance(sun.center())/Celestial.AU,rel,f.power.charge,f.power.propulsionConsumed,free,level.getChunkSource().getLoadedChunksCount());
            check(c.collectForceLoadedSubLevels().contains(c.getSubLevel(f.id())), "Lost persistent satellite plot");
            if (Files.exists(Path.of("stop-test"))) {
                log("DEEP_PLUTO_STOP_REQUEST elapsed=%d (incomplete)",t-launch);server.halt(false);return;
            }
            if(free<3.5) {
                log("DEEP_PLUTO_RESOURCE_GUARD elapsed=%d range=%.3f freeGiB=%.2f (incomplete)",t-launch,range,free);
                server.halt(false);return;
            }
        }
        check(f.power.charge>0 && t-launch<148000,"Empty or timed out before arrival");
        check(f.destination!=null&&p.id().equals(f.destination),"Wrong destination");
        if(range<=ship.radius()+p.radius()+2.5&&rel<.4) settled++;else settled=0;
        if(settled>=20) {
            log("DEEP_PLUTO_ARRIVAL ticks=%d simSeconds=%.3f peak=%.6f maxTickStep=%.6f minCharge=%.6f charge=%.8f propJ=%.8f grossJ=%.8f relativeSpeed=%.6f range=%.6f",
                    t-launch,(t-launch)/20.,peak,maxStep,minCharge,f.power.charge,f.power.propulsionConsumed,f.power.consumed,rel,range);
            log("DEEP_CRUISE_VERIFIED nativeTransfer=true");server.halt(false);
        }
    }
}
