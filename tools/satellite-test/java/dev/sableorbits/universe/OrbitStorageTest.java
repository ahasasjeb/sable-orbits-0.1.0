package dev.sableorbits.universe;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableNBTUtils;
import dev.sableorbits.SableOrbits;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;

import java.util.List;

public final class OrbitStorageTest {
    public static void run(GameTestHelper h, SolarSystem solar, ServerSubLevelContainer container) {
        var planet = solar.find(container, Celestial.NEPTUNE);
        var motion = ((OrbitPrecision.Plot) planet.getPlot()).sableOrbits$motion();
        var tag = SubLevelSerializer.toData(planet, List.of()).fullTag();
        var speed = SableNBTUtils.readVector3d(tag.getCompound("linear_velocity"));
        for (int i = 0; i < 100; i++) {
            tag = SubLevelSerializer.fromData(tag.copy()).fullTag();
            var restored = OrbitPrecision.restore(tag.getLongArray("sable_orbits_motion"),
                    planet.logicalPose().position(), speed);
            h.assertTrue(restored != null && java.util.Arrays.equals(motion.encode(), restored.encode()), "Lost orbital precision");
            tag.putLongArray("sable_orbits_motion", restored.encode());
        }
        var belt = BeltData.get(container.getLevel());
        var data = belt.save(new CompoundTag(), container.getLevel().registryAccess());
        var copy = BeltData.load(data, container.getLevel().registryAccess());
        h.assertTrue(copy.dormant.equals(belt.dormant), "Belt round trip");
        copy.advance(Long.MAX_VALUE, new Vector3d(), 10000);
        copy.advance(1, new Vector3d(), 10000);
        h.assertTrue(copy.dormant.equals(belt.dormant), "Time jump disturbed dormant belt");
        var earth = solar.find(container, Celestial.EARTH);
        var sun = solar.sun(container);
        var source = SableOrbits.center(sun);
        var shadow = SableOrbits.center(earth).sub(source).normalize(32).add(SableOrbits.center(earth));
        solar.sight.sample(solar, container);
        h.assertTrue(!solar.sight.clear(shadow, source, sun.getUniqueId()), "Solar eclipse missed");
        h.assertTrue(!solar.sight.clear(shadow, SableOrbits.center(earth), null), "Signal penetrated Earth");
        System.out.println("ORBIT_STORAGE 100 NBT cycles + belt + time jumps + eclipse passed");
    }
}
