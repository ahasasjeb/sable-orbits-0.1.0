package lvjia.nadir.universe;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.satellite.StationKeeping;
import lvjia.nadir.universe.OrbitMath.Elements;
import lvjia.nadir.universe.OrbitMath.State;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static lvjia.nadir.universe.Celestial.*;

/** One-shot generation. Runtime tracking and save restoration stay in SolarSystem. */
final class SystemGenerator {
    private static final double RING_TILT = Math.toRadians(27);
    private static final int HEIGHT = 192;
    private final SolarSystem solar;

    SystemGenerator(SolarSystem solar) {
        this.solar = solar;
    }

    private record Seed(ServerSubLevel body, Vector3d position, Vector3d velocity, Quaterniond rotation, Vector3d spin) {
        Seed(ServerSubLevel body) {
            this(body, new Vector3d(), new Vector3d(), new Quaterniond(), new Vector3d());
        }

        double mass() {
            return body.getMassTracker().getMass();
        }
    }

    private record Orbit(Celestial type, Elements elements) {}

    void generate(ServerSubLevelContainer container, BeltData belt) {
        List<Seed> system = new ArrayList<>();
        system.add(create(container, SUN));
        List<Orbit> orbits = new ArrayList<>();
        for (Celestial type : Celestial.values()) {
            if (type.primary == null && type.orbit != null) orbits.add(new Orbit(type, type.orbit));
        }
        Random random = new Random(container.getLevel().getSeed() ^ 0x5741544552L);
        orbits.add(new Orbit(WATER, Elements.solar(random.nextDouble(40, 48), random.nextDouble(0.02, 0.08),
                random.nextDouble(2, 9), random.nextDouble(360), random.nextDouble(360), random.nextDouble(360))));
        orbits.sort(Comparator.comparingDouble(orbit -> orbit.elements.axis()));

        // Start each outer family around the barycenter of the bodies interior to it.
        double innerMass = system.getFirst().mass();
        for (Orbit orbit : orbits) {
            State state = addFamily(container, system, orbit, innerMass);
            if (orbit.type == EARTH) {
                addTrojans(container, system, state, Lagrange.L4, -3, 3);
            } else if (orbit.type == JUPITER) {
                addTrojans(container, system, state, Lagrange.L4, -4, -0.8, 3);
                addTrojans(container, system, state, Lagrange.L5, -3, 0.8, 4);
            }
            innerMass = recenter(system);
        }
        place(container, system);
        launch(container);
        Seed sun = system.getFirst();
        belt.generate(container.getLevel(), Nadir.center(sun.body), sun.velocity, sun.mass());
    }

    private void launch(ServerSubLevelContainer container) {
        ServerSubLevel earth = solar.find(container, EARTH);
        if (earth == null || earth.getMassTracker().isInvalid()) return;
        Seed craft = create(container, SATELLITE);
        var flight = solar.flight;
        flight.launch(craft.body.getUniqueId(), earth.getUniqueId(), solar.scale());
        double speed = flight.radius() * StationKeeping.rate(EARTH, earth.getMassTracker().getMass(),
                craft.mass(), flight.radius(), solar.scale());
        craft.position.set(Nadir.center(earth)).add(flight.radius(), -HEIGHT, 0);
        container.physicsSystem().getPipeline().getLinearVelocity(earth, craft.velocity);
        craft.velocity.z += speed;
        place(container, List.of(craft));
    }

    private State addFamily(ServerSubLevelContainer container, List<Seed> system, Orbit orbit, double innerMass) {
        List<Seed> family = family(container, orbit.type);
        double mass = orbit.type.fragment() ? 0 : recenter(family);
        double axis = orbit.elements.axis();
        double speed = OrbitMath.circularRelativeSpeed(axis * axis, innerMass, mass, OrbitMath.PLANET_G);
        State state = orbit.elements.initial(speed);
        for (Seed seed : family) {
            seed.position.add(state.position());
            seed.velocity.add(state.velocity());
        }
        system.addAll(family);
        return state;
    }

    private static void place(ServerSubLevelContainer container, List<Seed> system) {
        var pipeline = container.physicsSystem().getPipeline();
        for (Seed seed : system) {
            ServerSubLevel body = seed.body;
            Pose3d pose = body.logicalPose();
            pose.position().set(seed.position).add(0, HEIGHT, 0);
            pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
            pose.orientation().set(seed.rotation);
            pipeline.teleport(body, pose.position(), pose.orientation());
            SolarSystem.initializeMotion(body, pipeline, seed.velocity, seed.spin);
        }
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
            planet.rotation.rotateX(RING_TILT);
            planet.spin.rotateX(RING_TILT);
            addRing(container, family, 12, 24.5, 0);
            addRing(container, family, 16, 32.5, 0.21);
        }
        for (Celestial moon : Celestial.values()) {
            if (moon.primary != type) continue;
            Seed satellite = create(container, moon);
            orbit(satellite, planet, moon.orbit, type);
            family.add(satellite);
        }
        return family;
    }

    private void addRing(ServerSubLevelContainer container, List<Seed> family, int count, double radius, double start) {
        for (int i = 0; i < count; i++) {
            Seed ice = create(container, ICE);
            Elements orbit = new Elements(solar.scale().length(radius), 0, RING_TILT,
                    start + i * Math.TAU / count, 0, 0);
            orbit(ice, family.getFirst(), orbit, SATURN);
            family.add(ice);
        }
    }

    private void orbit(Seed seed, Seed planet, Elements orbit, Celestial host) {
        double radius = orbit.axis();
        double gravity = OrbitMath.pairGravity(host, solar.typeOf(seed.body)) + host.localGravity(radius * radius, solar.scale());
        double speed = OrbitMath.circularRelativeSpeed(radius * radius, planet.mass(),
                solar.typeOf(seed.body).fragment() ? 0 : seed.mass(), gravity);
        State state = orbit.initial(speed);
        seed.position.set(state.position());
        seed.velocity.set(state.velocity());
        // JOML 1.10.5's rotationX writes the cosine into z. Compose from identity instead.
        seed.rotation.rotateX(orbit.tilt()).rotateY(-orbit.longitude());
        seed.spin.set(0, -speed / radius, 0).rotateX(orbit.tilt());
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
        Pose3d pose = new Pose3d();
        pose.position().set(0, HEIGHT, 0);
        ServerSubLevel body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        solar.register(container, body, type);
        if (type == WATER) {
            WaterPlanet.build(body, solar.scale());
        } else if (type.side == 0) {
            var shape = Fragments.shape(type, body.getUniqueId());
            buildFragment(body, shape, Fragments.fullMask(shape.size()));
        } else {
            buildSurface(body, type);
        }
        Seed seed = new Seed(body);
        seed.spin.y = type.spinRate();
        return seed;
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

    private static void buildSurface(ServerSubLevel body, Celestial type) {
        var plot = body.getPlot();
        int half = type.side / 2;
        int span = type.side - 1;
        BlockPos low = plot.getCenterBlock().offset(-half, -half, -half);
        BlockPos high = low.offset(span, span, span);
        ChunkPos.rangeClosed(new ChunkPos(low), new ChunkPos(high)).forEach(plot::newEmptyChunk);
        Block block = switch (type) {
            case SUN -> Nadir.STAR_SHELL.get();
            case JUPITER, SATURN, URANUS, NEPTUNE -> Nadir.MANTLE.get();
            case MOON, PHOBOS, DEIMOS, IO, EUROPA, GANYMEDE, CALLISTO, TITAN, ENCELADUS,
                    TITANIA, OBERON, TRITON -> Nadir.DEBRIS.get();
            default -> Nadir.CRUST.get();
        };
        // A sealed shell keeps all six faces solid without simulating the interior of a gas giant.
        boolean shell = type.side >= 18;
        // Visit a sealed shell in O(side²), not its O(side³) empty interior.
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        var state = block.defaultBlockState();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (int x = low.getX(); x <= high.getX(); x++) {
            for (int z = low.getZ(); z <= high.getZ(); z++) {
                boolean face = !shell || x == low.getX() || x == high.getX() || z == low.getZ() || z == high.getZ();
                int step = face ? 1 : high.getY() - low.getY();
                for (int y = low.getY(); y <= high.getY(); y += step) {
                    body.getLevel().setBlock(at.set(x, y, z), state, flags);
                }
            }
        }
    }
}
