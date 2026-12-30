package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableNBTUtils;
import lvjia.nadir.Nadir;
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
        h.assertTrue(solar.scale() == SystemScale.EXPANDED && copy.scale == solar.scale(), "Scale marker lost");
        // A previous release has this exact belt record format but no scale marker. Loading it must
        // preserve all 2,034 trajectories, rather than regenerating blocks or rewriting velocities.
        var oldTag = data.copy();
        oldTag.remove("blocks_per_au");
        var old = BeltData.load(oldTag, container.getLevel().registryAccess());
        h.assertTrue(old.scale == SystemScale.LEGACY && old.dormant.equals(belt.dormant), "Legacy layout changed");
        copy.advance(Long.MAX_VALUE, new Vector3d(), 10000);
        copy.advance(1, new Vector3d(), 10000);
        h.assertTrue(copy.dormant.equals(belt.dormant), "Time jump disturbed dormant belt");
        var earth = solar.find(container, Celestial.EARTH);
        var sun = solar.sun(container);
        int side = solar.side(Celestial.EARTH, earth);
        var plot = earth.getPlot();
        var anchor = plot.getCenterBlock();
        var game = container.getLevel();
        int min = -side/2, max = min+side-1;
        h.assertTrue(side == 27 && solar.side(Celestial.SUN, sun) == 82, "New geometry not generated");
        h.assertTrue(game.getBlockState(anchor.offset(min,min,min)).is(Nadir.CRUST.get()) &&
                game.getBlockState(anchor.offset(max,max,max)).is(Nadir.CRUST.get()) &&
                game.isEmptyBlock(anchor.offset(max+1,0,0)) && game.isEmptyBlock(anchor), "Wrong hollow surface extent");
        double expected = 13*13*13*.1*solar.scale().massScale();
        h.assertTrue(Math.abs(earth.getMassTracker().getMass()/expected-1) < .001, "Effective Earth inertia mismatch");
        var source = Nadir.center(sun);
        double earthAu = Nadir.center(earth).distance(source) / solar.scale().au();
        double moonRange = Nadir.center(earth).distance(Nadir.center(solar.find(container, Celestial.MOON)));
        double erisRange = Nadir.center(solar.find(container, Celestial.ERIS)).distance(source);
        h.assertTrue(earthAu > .96 && earthAu < 1.04 && moonRange > 38 && moonRange < 50 && erisRange < 50_000,
                "Generated heliocentric/lunar scale mismatch");
        System.out.println("SYSTEM_SCALE_OK au=512 earthSide="+side+" earthAU="+earthAu+" moon="+moonRange+" eris="+erisRange);
        var shadow = Nadir.center(earth).sub(source).normalize(32).add(Nadir.center(earth));
        solar.sight.sample(solar, container);
        h.assertTrue(!solar.sight.clear(shadow, source, sun.getUniqueId()), "Solar eclipse missed");
        h.assertTrue(!solar.sight.clear(shadow, Nadir.center(earth), null), "Signal penetrated Earth");
        System.out.println("ORBIT_STORAGE 100 NBT cycles + belt + time jumps + eclipse passed");
    }
}
