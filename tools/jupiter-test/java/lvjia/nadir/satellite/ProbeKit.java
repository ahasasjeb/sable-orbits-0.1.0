package lvjia.nadir.satellite;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.universe.OrbitDemo;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;

/** A real manufactured kit. State-vector initialization ends before the onboard Lua program starts. */
record ProbeKit(Satellite flight, ServerComputer computer) {
    static ProbeKit launch(ServerSubLevelContainer container, SolarSystem system, Vector3d origin,
                           Vector3d velocity, String startup) {
        var level = container.getLevel();
        var before = new HashSet<>(system.users.craft.keySet());
        if (!Workshop.deploy(level, OrbitalSpace.local(level, origin), new ItemStack(Workshop.KIT.get())))
            throw new IllegalStateException("Could not deploy satellite kit at " + origin);
        var flight = system.users.craft.entrySet().stream().filter(e -> !before.contains(e.getKey())).findFirst().orElseThrow().getValue();
        var body = (ServerSubLevel) container.getSubLevel(flight.id());
        var mount = body.getPlot().getCenterBlock().south();
        var pcBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced"));
        level.setBlockAndUpdate(mount, pcBlock.defaultBlockState());
        var pc = ((AbstractComputerBlockEntity) level.getBlockEntity(mount)).createServerComputer();
        try (var file = pc.createRootMount().openFile("startup.lua",
                Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))) {
            var data = ByteBuffer.wrap(startup.getBytes(StandardCharsets.UTF_8));
            while (data.hasRemaining()) file.write(data);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        // Production implementation of /sableorbit velocity. Never set again by the test after this point.
        OrbitDemo.setVelocity(container.physicsSystem().getPhysicsHandle(body), velocity);
        OrbitalSpace.attach(body, OrbitalSpace.offset(level, origin.y));
        pc.turnOn();
        return new ProbeKit(flight, pc);
    }
}
