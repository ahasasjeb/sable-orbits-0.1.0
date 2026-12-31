package lvjia.nadir.satellite;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import lvjia.nadir.gravity.GravityDevices;
import lvjia.nadir.test.TerminalText;
import lvjia.nadir.thruster.ThrusterEntity;
import lvjia.nadir.thruster.Thrusters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.Set;

final class ComputerTest {
    static ServerComputer boot(ServerLevel level, BlockPos pos, String script) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced"));
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var computer = ((AbstractComputerBlockEntity) level.getBlockEntity(pos)).createServerComputer();
        try (var file = computer.createRootMount().openFile("startup.lua",
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))) {
            String source = "local ok,e=pcall(function()\n" + script
                    + "\nend)\nos.setComputerLabel(ok and 'pass' or tostring(e):sub(-30))";
            file.write(ByteBuffer.wrap(source.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        computer.turnOn();
        return computer;
    }

    static void run(GameTestHelper h, ServerLevel space, BlockPos anchor, Runnable complete) {
        var onboard = boot(space, anchor.south(), """
                assert(orbit.isOnboard(), "onboard")
                local ok, why = pcall(orbit.panel, "both", 90)
                assert(orbit.panels().automatic and not ok, "natural panels")
                assert(why:find("自然卫星自动追日", 1, true), "Unicode Java error")
                local unknown, ascii = pcall(orbit.inspect, "missing")
                assert(not unknown and ascii:find("Unknown target", 1, true), "ASCII Java error")
                assert(sublevel and fs.exists("rom/programs/orbits/survey.lua"), "CC Sable or ROM missing")
                assert(orbit.telemetry().mass > 12, "mass")
                local earth = orbit.inspect("earth")
                assert(earth.distance > 0 and orbit.inspect(earth.id).type == "earth")
                assert(earth.surface.kmPerBlock == 1000
                    and math.abs(earth.surface.width * earth.surface.kmPerBlock - earth.diameterKm) < 1e-6
                    and earth.surface.altitudeKm > 0 and earth.surface.pressureBar >= 0, "planetary surface")
                assert(earth.j2000.eccentricity > 0 and earth.j2000.axisKm > 1.49e8, "elliptic orbit")
                assert(not pcall(orbit.inspect,"missing") and not pcall(satcom.open,-1), "invalid input")
                satcom.open(50)
                satcom.close(50)
                satcom.open(50)
                print("listening")
                local _,ch,reply,message = os.pullEvent("satcom_message")
                assert(ch==50 and message=="ping", "bad uplink")
                print("got ping")
                orbit.attitude("track","earth")
                local id=orbit.capture("optical",128,72)
                repeat sleep(0.1) until orbit.photo(id).progress==100
                assert(orbit.readPhoto(id,1):sub(2,4)=="PNG","photo")
                satcom.transmit(reply,50,"pong")
                print("sent pong")
                while true do
                  local _,ch,reply,msg,link = os.pullEvent("satcom_message")
                  if link=="modem" then
                    satcom.transmit(reply,50,msg)
                    print("sent modem")
                    return
                  end
                end
                """);
        BlockPos pos = h.absolutePos(new BlockPos(1, 2, 1));
        for (var at : new BlockPos[]{pos.east(), pos.west()}) {
            h.getLevel().setBlockAndUpdate(at, Thrusters.CREATIVE.get().defaultBlockState());
            ((ThrusterEntity) h.getLevel().getBlockEntity(at)).advanced = true;
        }
        h.getLevel().setBlockAndUpdate(pos.below(), GravityDevices.GENERATOR.get().defaultBlockState());
        var ground = boot(h.getLevel(), pos, """
                assert(not orbit.isOnboard() and not pcall(orbit.telemetry), "ground bypass")
                local a,b = peripheral.find("orbit_thruster")
                assert(a and b and a.status().id ~= b.status().id, "thrusters")
                a.setAlias("probe")
                assert(not pcall(b.setAlias,"PROBE"),"duplicate alias")
                a.pulse(42,3)
                local g = assert(peripheral.find("orbit_gravity"), "gravity peripheral")
                g.setMode("open")
                g.setGravity(50)
                g.setRadius(4)
                local field = g.status()
                assert(field.gravity == 50 and field.radius == 4 and field.id:match("^#g") and field.open, "field")
                assert(not pcall(g.setRadius,17), "unbounded radius")
                g.setEnabled(false)
                assert(not g.status().active, "gravity off")
                satcom.open(51)
                local modem = peripheral.find("modem")
                if not modem then sleep(0.5) modem = assert(peripheral.find("modem"), "modem missing") end
                modem.open(52)
                print("sending ping")
                local blob = ""
                for i=0,255 do blob=blob..string.char(i) end
                while true do
                  satcom.transmit(50,51,"ping")
                  local t=os.startTimer(1)
                  repeat
                    local ev,ch,reply,message = os.pullEvent()
                    if ev=="satcom_message" and message=="pong" then
                      modem.transmit(50,52,blob)
                      print("sent modem")
                      local _,side,channel,reply,bytes = os.pullEvent("modem_message")
                      assert(channel==52 and reply==50 and bytes==blob, "modem bytes")
                      return
                    end
                  until ev=="timer" and ch==t
                end
                """);
        var modem = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:wireless_modem_normal"));
        h.getLevel().setBlockAndUpdate(pos.above(), modem.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING, net.minecraft.core.Direction.DOWN));
        h.startSequence().thenWaitUntil(() -> h.assertTrue(h.getTick() > 1500 ||
                onboard.getLabel() != null && ground.getLabel() != null, "Waiting for CC")).thenExecute(() -> {
            System.out.println("SABLE_CC_TEST onboard=" + onboard.getLabel() + " ground=" + ground.getLabel());
            if (onboard.getLabel() == null || ground.getLabel() == null) {
                for (var pc : new ServerComputer[]{onboard, ground}) {
                    var screen = pc.getTerminalState().create();
                    for (int row = 0; row < screen.getHeight(); row++) {
                        var line = TerminalText.line(screen, row);
                        if (!line.isEmpty()) System.out.println("CC_TEST " + pc.getID() + " " + line);
                    }
                }
            }
            h.assertTrue("pass".equals(onboard.getLabel()) && "pass".equals(ground.getLabel()), "CC integration");
            complete.run();
        });
    }
}
