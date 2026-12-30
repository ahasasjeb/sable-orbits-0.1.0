package lvjia.nadir.fleet;

import lvjia.nadir.satellite.StationKeeping;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SystemScale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class PatrolLayoutTest {
    private static final SystemScale EXPANDED = SystemScale.EXPANDED;
    private static final SystemScale LEGACY = SystemScale.LEGACY;

    @Test void seededPatrolBandsClearRealMoonSurfacesWithoutCollapsingRoutesOrRescalingEverything() {
        record Band(FleetRoute.Size size, Celestial port, Celestial second) {}
        var shifts = new HashMap<Band, Integer>();
        var moved = EnumSet.noneOf(Celestial.class);
        var unchanged = EnumSet.noneOf(Celestial.class);
        var jupiterRadii = new HashSet<Double>();
        for (int seed = 0; seed < 512; seed++) {
            for (var old : FleetRoute.plan(seed)) {
                assertSame(old, old.forLayout(LEGACY));
                var r = old.forLayout(EXPANDED);
                assertEquals(old.number(), r.number());
                assertEquals(old.size(), r.size());
                assertEquals(old.phase(), r.phase());
                assertEquals(old.primary(), r.primary());
                assertEquals(old.second(), r.second());
                assertEquals(old.speed(), r.speed());
                assertEquals(old.direction(), r.direction());
                assertEquals(old.livery(), r.livery());
                assertEquals(old.weave(), r.weave());
                assertEquals(old.dwell(), r.dwell());
                assertEquals(old.avoids(), r.avoids());
                assertEquals(old.formation(), r.formation());
                assertEquals(old.mission(), r.mission());
                assertEquals(old.radius()*Math.sin(old.tilt()), r.radius()*Math.sin(r.tilt()), 1e-10);
                if (r.mission() == FleetRoute.Mission.FORMATION) {
                    assertSame(old, r);
                    double closest = Math.hypot(r.radius()+r.lateral(), r.trailing());
                    assertTrue(closest > StationKeeping.outerMoonRadius(Celestial.EARTH, EXPANDED) + r.size().stockClearance());
                    continue;
                }
                if (r.mission() == FleetRoute.Mission.IMPACT || r.primary() == Celestial.SUN) {
                    assertSame(old, r);
                    continue;
                }
                double outside = StationKeeping.outerMoonRadius(r.primary(), EXPANDED);
                if (r.second() != null) outside = Math.max(outside, StationKeeping.outerMoonRadius(r.second(), EXPANDED));
                assertTrue(r.radius() >= outside + r.size().stockClearance(), r::toString);
                var band = new Band(r.size(),r.primary(),r.second());
                int shift = (int)Math.round(r.radius() - old.radius());
                assertEquals(shift, r.radius() - old.radius(), 1e-8);
                Integer previous = shifts.putIfAbsent(band, shift);
                if (previous != null) assertEquals(previous.intValue(), shift);
                (shift == 0 ? unchanged : moved).add(r.primary());
                if (r.primary() == Celestial.JUPITER && r.size() == FleetRoute.Size.COURIER) jupiterRadii.add(r.radius());
            }
        }
        assertTrue(moved.containsAll(EnumSet.of(Celestial.EARTH,Celestial.JUPITER,Celestial.SATURN,
                Celestial.URANUS,Celestial.NEPTUNE)));
        assertTrue(unchanged.containsAll(EnumSet.of(Celestial.VENUS,Celestial.MERCURY,Celestial.PLUTO)));
        assertTrue(jupiterRadii.size() > 50, "Do not clamp all ships to the same safe orbit");
    }

    @Test void existingFleetRecordsKeepTheirChartAndAnEarlyListDoesNotChooseForAFreshWorld() {
        var legacy = new CompoundTag();
        var ships = new ListTag();
        var ship = new CompoundTag();
        ship.putUUID("id", UUID.fromString("f5cf1b1e-a98f-4475-b1d0-d151300dbe69"));
        ship.putInt("number", 1); ship.putDouble("x", 384); ship.putDouble("y", 123); ship.putDouble("z", -91);
        ships.add(ship);
        legacy.put("ships", ships);
        var loaded = Fleet.load(2, legacy);
        loaded.chooseChart(EXPANDED); // even a legacy ledger found in a new layout is immutable
        var saved = loaded.save(new CompoundTag(), null);
        assertEquals((int)LEGACY.au(), saved.getInt("patrol_au"));
        assertEquals(ships, saved.getList("ships", Tag.TAG_COMPOUND));

        var neverLaunched = new Fleet(2).save(new CompoundTag(), null);
        assertEquals(0, neverLaunched.getInt("patrol_au"));
        var fresh = Fleet.load(2, neverLaunched);
        fresh.chooseChart(EXPANDED);
        var fromDisk = Fleet.load(2, fresh.save(new CompoundTag(), null));
        fromDisk.chooseChart(LEGACY); // cannot rewrite an already issued chart
        assertEquals((int)EXPANDED.au(), fromDisk.save(new CompoundTag(), null).getInt("patrol_au"));
    }
}
