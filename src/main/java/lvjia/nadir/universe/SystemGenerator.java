package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.world.EarthTerrain;
import lvjia.nadir.world.GenerationProgress;
import lvjia.nadir.world.PlanetTerrain;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.satellite.StationKeeping;
import lvjia.nadir.universe.OrbitMath.Elements;
import lvjia.nadir.universe.OrbitMath.State;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

import static lvjia.nadir.universe.Celestial.*;

/** One-shot generation. Runtime tracking and save restoration stay in SolarSystem. */
final class SystemGenerator {
    private final SolarSystem solar;
    private int bodyIndex;
    private List<EarthTerrain.Resident> residents = List.of();

    SystemGenerator(SolarSystem solar) {
        this.solar = solar;
    }

    private record Seed(ServerSubLevel body, Vector3d position, Vector3d velocity, Quaterniond rotation, Vector3d spin) {
        Seed(ServerSubLevel body, Celestial type) {
            this(body, new Vector3d(), new Vector3d(), type.initialOrientation(), new Vector3d());
            rotation.transform(spin.set(0, type.spinRate(), 0));
        }

        double mass() {
            return body.getMassTracker().getMass();
        }
    }

    void generate(ServerSubLevelContainer container, BeltData belt) {
        List<Seed> system = new ArrayList<>();
        Seed sun = create(container, SUN);
        system.add(sun);
        for (Celestial type : Celestial.values()) {
            if (type.primary != null || type.orbit == null) continue;
            List<Seed> family = family(container, type);
            double mass = recenter(family);
            State state = type.orbit.around(sun.mass(), mass);
            for (Seed seed : family) {
                seed.position.add(state.position());
                seed.velocity.add(state.velocity());
            }
            system.addAll(family);
            if (type == EARTH) {
                addTrojans(container, system, state, Lagrange.L4, -3, 3);
            } else if (type == JUPITER) {
                addTrojans(container, system, state, Lagrange.L4, -4, -0.8, 3);
                addTrojans(container, system, state, Lagrange.L5, -3, 0.8, 4);
            }
        }
        // Horizons gives every family relative to the same Sun. Recenter the
        // entire system once, preserving all heliocentric position/velocity pairs.
        GenerationProgress.stage("orbits");
        recenter(system);
        for (Seed seed : system) {
            seed.position.y += OrbitalSpace.PLANE;
            place(container, seed);
        }
        if (PlanetaryWorld.isSurface(container.getLevel())) {
            EarthRotation.sync(container.getLevel(), container, solar);
            for (var resident : residents) resident.spawn(container.getLevel());
        }
        GenerationProgress.stage("satellite");
        launch(container);
        GenerationProgress.stage("belt");
        belt.generate(container.getLevel(), Nadir.center(sun.body), sun.velocity, sun.mass());
    }

    private void launch(ServerSubLevelContainer container) {
        ServerSubLevel earth = solar.find(container, EARTH);
        if (earth == null || earth.getMassTracker().isInvalid()) return;
        Seed craft = create(container, SATELLITE);
        double axis = PlanetaryWorld.isSurface(container.getLevel()) ? 136 : StationKeeping.DEFAULT_AXIS;
        solar.flight.launch(craft.body.getUniqueId(), earth.getUniqueId(), axis);
        var orbit = new Elements(axis, StationKeeping.DEFAULT_ECCENTRICITY,
                StationKeeping.DEFAULT_INCLINATION, 0, 0, 0);
        var state = orbit.around(earth.getMassTracker().getMass(), craft.mass());
        craft.position.set(Nadir.center(earth)).add(state.position());
        OrbitalSpace.velocity(earth, container.physicsSystem().getPipeline(), craft.velocity).add(state.velocity());
        craft.rotation.set(orbit.plane());
        place(container, craft);
    }

    private static void place(ServerSubLevelContainer container, Seed seed) {
        ServerSubLevel body = seed.body;
        Pose3d pose = body.logicalPose();
        pose.position().set(seed.position);
        pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
        pose.orientation().set(seed.rotation);
        SolarSystem.initializeMotion(body, container.physicsSystem().getPipeline(), seed.velocity, seed.spin);
    }

    private void addTrojans(ServerSubLevelContainer container, List<Seed> system, State orbit,
                            Lagrange point, double... offsets) {
        for (double offset : offsets) {
            State state = orbit.rotated(point.angle + Math.toRadians(offset));
            Seed rock = create(container, TROJAN);
            rock.position.set(state.position());
            rock.velocity.set(state.velocity());
            system.add(rock);
        }
    }

    private List<Seed> family(ServerSubLevelContainer container, Celestial type) {
        List<Seed> family = new ArrayList<>();
        Seed planet = create(container, type);
        family.add(planet);
        if (type == SATURN) {
            // Samples of the Maxwell ringlet and F ring, NASA Saturnian Rings Fact Sheet.
            addRing(container, family, 12, PlanetaryWorld.isSurface(container.getLevel()) ? 97_000 : 87_491, 0.00034);
            addRing(container, family, 16, 139_826, 0.0026);
        }
        for (Celestial moon : Celestial.values()) {
            if (moon.primary != type) continue;
            Seed satellite = create(container, moon);
            var orbit = PlanetaryWorld.isSurface(container.getLevel()) ? moon.physicalOrbit() : moon.orbit;
            State state = orbit.around(planet.mass(), satellite.mass());
            satellite.position.set(state.position());
            satellite.velocity.set(state.velocity());
            family.add(satellite);
        }
        return family;
    }

    private void addRing(ServerSubLevelContainer container, List<Seed> family, int count, double km, double e) {
        var saturn = family.getFirst();
        for (int i = 0; i < count; i++) {
            Seed ice = create(container, ICE);
            double phase = i * Math.TAU / count;
            var orbit = new Elements(km / OrbitMath.KM_PER_BLOCK, e, 0, 0, 0, phase);
            State state = orbit.around(saturn.mass(), 0);
            ice.rotation.set(saturn.rotation).rotateY(-phase);
            saturn.rotation.transform(state.position(), ice.position);
            saturn.rotation.transform(state.velocity(), ice.velocity);
            ice.position.cross(ice.velocity, ice.spin).div(ice.position.lengthSquared());
            family.add(ice);
        }
    }

    private double recenter(List<Seed> seeds) {
        Vector3d center = new Vector3d();
        Vector3d momentum = new Vector3d();
        double mass = 0;
        for (Seed seed : seeds) {
            if (solar.typeOf(seed.body).fragment()) continue;
            center.fma(seed.mass(), seed.position);
            momentum.fma(seed.mass(), seed.velocity);
            mass += seed.mass();
        }
        center.div(mass);
        momentum.div(mass);
        for (Seed seed : seeds) {
            seed.position.sub(center);
            seed.velocity.sub(momentum);
        }
        return mass;
    }

    private Seed create(ServerSubLevelContainer container, Celestial type) {
        if (type.coreMass > 0) GenerationProgress.beginBody(type, ++bodyIndex);
        Pose3d pose = new Pose3d();
        pose.position().set(0, OrbitalSpace.PLANE, 0);
        ServerSubLevel body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        solar.register(container, body, type);
        if (type.coreMass > 0 && PlanetaryWorld.isSurface(container.getLevel())) {
            var generated = PlanetTerrain.build(body, type);
            if (type == EARTH) residents = generated;
        } else if (type.coreMass > 0) {
            // The flight lab uses remote optical models.
            var plot = body.getPlot();
            plot.newEmptyChunk(plot.getCenterChunk());
            body.getLevel().setBlock(plot.getCenterBlock(), Nadir.CORE.get().defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        } else {
            var shape = Fragments.shape(type, body.getUniqueId());
            buildFragment(body, shape, Fragments.fullMask(shape.size()));
        }
        return new Seed(body, type);
    }

    static void buildFragment(ServerSubLevel body, List<Fragments.Piece> shape, long pieces) {
        var plot = body.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        for (int i = 0; i < shape.size(); i++) {
            if ((pieces & 1L << i) == 0) continue;
            var piece = shape.get(i);
            BlockPos at = plot.getCenterBlock().offset(piece.offset());
            body.getLevel().setBlock(at, piece.block().defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }
}
