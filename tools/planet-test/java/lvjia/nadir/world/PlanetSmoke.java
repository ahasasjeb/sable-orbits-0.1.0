package lvjia.nadir.world;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.EnumSet;

import static lvjia.nadir.universe.Celestial.*;

@EventBusSubscriber(modid = Nadir.ID)
public final class PlanetSmoke {
    private static void check(boolean condition, String error) {
        if (!condition) throw new IllegalStateException(error);
    }

    @SubscribeEvent
    public static void run(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick < 10) return;
        var level = server.overworld();
        var container = SubLevelContainer.getContainer(level);
        var solar = Nadir.system(level, container);
        boolean ocean = level.getSeed() == -138693580789049402L;
        if (tick == 10) {
            check(PlanetaryWorld.isSurface(level) && server.levelKeys().size() == 3, "Invalid preset");
            check(level.isEmptyBlock(new BlockPos(0, 64, 0)), "Unexpected detached terrain");
            check(GravityFields.planets(level).size() == 43, "Planet count");
            int blocks = 0;
            for (Celestial type : values()) {
                if (type.side == 0) continue;
                var body = solar.find(container, type);
                check(body != null && !body.getMassTracker().isInvalid(), "Missing body " + type);
                var core = body.getPlot().getCenterBlock();
                check(level.getBlockState(core).is(Nadir.MASS_CORE.get()), "Missing core " + type);
                double mass = body.getMassTracker().getMass();
                check(Math.abs(mass / type.coreMass - 1) < .00001, "Mass mismatch " + type + " " + mass);
                int radius = type.width() / 2;
                for (var direction : Direction.values()) {
                    var pos = PlanetTravel.top(level, core.relative(direction, radius + (type == EARTH ? 18 : 0)), direction,
                            radius + (type == EARTH ? 17 : 0));
                    check(pos != null && Sable.HELPER.getContaining(level, pos) == body,
                            "Incomplete plot " + type + " " + pos);
                    checkColumn(body, type, direction, pos);
                }
                for (var holder : body.getPlot().getLoadedChunks()) {
                    for (var section : holder.getChunk().getSections()) if (!section.hasOnlyAir()) blocks++;
                }
                check(OrbitalSpace.active(body) && Nadir.center(body).isFinite(), "Orbit " + type);
                if (type.primary != null) {
                    double distance = Nadir.center(body).distance(Nadir.center(solar.find(container, type.primary)));
                    double limit = Math.sqrt(3) * .5 * (type.width() + type.primary.width());
                    check(distance > limit, "Intersecting orbits " + type + " distance=" + distance);
                }
            }
            System.out.println("PLANETS_PHYSICAL sections=" + blocks);
            var earth = solar.find(container, EARTH);
            var biomes = new java.util.HashSet<String>();
            var materials = new java.util.HashSet<net.minecraft.world.level.block.Block>();
            for (var holder : earth.getPlot().getLoadedChunks()) {
                for (var section : holder.getChunk().getSections()) {
                    if (section.hasOnlyAir()) continue;
                    section.getBiomes().getAll(b -> biomes.add(b.unwrapKey().orElseThrow().location().toString()));
                    section.getStates().getAll(state -> materials.add(state.getBlock()));
                }
            }
            check(biomes.size() >= 3 && !biomes.contains("minecraft:the_void"), "Missing vanilla biomes " + biomes);
            check(materials.contains(Blocks.IRON_ORE) && materials.contains(Blocks.WATER)
                    && (ocean ? materials.contains(Blocks.SEAGRASS) && materials.contains(Blocks.KELP)
                    : materials.stream().anyMatch(b -> b.defaultBlockState().is(net.minecraft.tags.BlockTags.LOGS))),
                    "Missing natural resources " + materials);
            System.out.println("PLANETS_SURVIVAL biomes=" + biomes + " materials=" + materials.size());
            if (ocean) WaterChecks.generated(earth);
            edits(earth);
            walk(earth);
            walk(solar.find(container, DEIMOS));
            for (var type : new Celestial[]{JUPITER, SATURN, URANUS, NEPTUNE}) {
                descend(solar.find(container, type), type);
            }
            if (ocean) {
                WaterChecks.start(earth);
                server.tickRateManager().requestGameToSprint(100);
            } else {
                LandingChecks.start(container, solar);
            }
        }
        if (ocean) {
            if (tick < 110) return;
            WaterChecks.verify(solar.find(container, EARTH));
        } else if (!LandingChecks.tick(container, solar, tick - 10)) {
            return;
        }
        server.saveEverything(false, true, true);
        com.mojang.logging.LogUtils.getLogger().info("PLANETS_COMPLETE mspt={}", server.getAverageTickTimeNanos() / 1e6);
        server.halt(false);
    }

    private static void checkColumn(ServerSubLevel body, Celestial type, Direction face, BlockPos top) {
        var level = body.getLevel();
        var center = body.getPlot().getCenterBlock();
        int radius = type.width() / 2;
        if (Atmosphere.giant(type)) {
            check(top.equals(center.relative(face, type.solidRadius())), "Solid gas layer " + type);
            for (int i = radius; i > type.solidRadius(); i--) {
                check(level.isEmptyBlock(center.relative(face, i)), "Obstructed descent " + type + " " + i);
            }
        } else if (type == SUN) {
            var surface = level.getBlockState(top);
            check(surface.is(Nadir.SOLAR_PLASMA.get()) && surface.getLightEmission(level, top) >= 12,
                    "Dark photosphere " + face);
            for (int i = 1; i <= radius; i++) {
                var state = level.getBlockState(center.relative(face, i));
                check(state.is(Nadir.SOLAR_PLASMA.get()) && state.getFluidState().isEmpty()
                        && !state.isRandomlyTicking() && !state.hasBlockEntity(), "Active plasma " + i);
            }
        } else if (type == MOON || type == IO || type == GANYMEDE || type == EUROPA) {
            check(level.getBlockState(center.relative(face, 1)).is(Blocks.RAW_IRON_BLOCK), "Metal core " + type);
            check(level.getBlockState(center.relative(face, radius / 2)).is(type == MOON || type == IO
                    ? Blocks.BLACKSTONE : Blocks.DEEPSLATE), "Mantle " + type);
        }
        switch (type) {
            case EUROPA, GANYMEDE, CALLISTO, MIMAS, ENCELADUS, DIONE, ARIEL, UMBRIEL, TITANIA,
                    OBERON, TRITON, PLUTO -> {
                check(level.getFluidState(top).isEmpty(), "Exposed ocean " + type);
                boolean ocean = false;
                for (int i = 1; i < radius; i++) {
                    if (level.getBlockState(center.relative(face, i)).is(Blocks.WATER)) ocean = true;
                }
                check(ocean, "Missing ocean " + type + " " + face);
            }
        }
    }

    private static void descend(ServerSubLevel body, Celestial type) {
        var player = FakePlayerFactory.getMinecraft(body.getLevel());
        var center = body.getPlot().getCenterBlock();
        var start = new Vector3d(center.getX() + .5, center.getY() + .5, center.getZ() + .5);
        start.y += type.width() * .5 + 3 + SurfaceWalker.RADIUS;
        var walker = stand(body, start);
        int ticks = 0;
        double previousDepth = -4;
        do {
            check(walker.travel(player, Vec3.ZERO, false), "Lost giant " + type);
            double depth = -PlanetAtlas.near(player).altitude();
            check(depth > previousDepth || player.onGround(), "Descent stalled " + type + " at " + depth);
            previousDepth = depth;
            ticks++;
        } while (!player.onGround());
        var surface = PlanetAtlas.near(player);
        check(surface != null && Math.abs(surface.local().y - type.solidRadius() - .5 - SurfaceWalker.RADIUS) < .001,
                "Unexpected support inside " + type + " " + surface);
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(null);
        System.out.println("PLANETS_DESCENT " + type + " ticks=" + ticks);
    }

    private static void edits(ServerSubLevel earth) {
        var level = earth.getLevel();
        var center = earth.getPlot().getCenterBlock();
        int radius = EARTH.width() / 2;
        var edge = center.east(radius).south(radius);
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var mass = earth.getMassTracker().getMass();
        for (var cell : new BlockPos[]{edge.east(), edge.east().south(), edge.south()}) {
            before.put(cell, level.getBlockState(cell));
            level.setBlockAndUpdate(cell, Blocks.IRON_BLOCK.defaultBlockState());
            check(Sable.HELPER.getContaining(level, cell) == earth && level.getBlockState(cell).is(Blocks.IRON_BLOCK),
                    "Build split at edge");
        }
        for (int x = -radius - 18; x <= radius + 18; x++) {
            var at = center.offset(x, 2, 2);
            before.put(at, level.getBlockState(at));
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
            check(level.isEmptyBlock(at), "Blocked tunnel");
        }
        check(earth.getMassTracker().getMass() < mass - 20 * EARTH.blockMass(false), "No excavated mass");
        before.forEach((pos, state) -> level.setBlock(pos, state, 2 | 16));
        check(Math.abs(mass - earth.getMassTracker().getMass()) < 1, "Restored mass");
        System.out.println("PLANETS_CROSS_EDGE_BUILD_AND_TUNNEL");
    }

    private static void walk(ServerSubLevel body) {
        var player = FakePlayerFactory.getMinecraft(body.getLevel());
        var center = body.getPlot().getCenterBlock();
        var start = new Vector3d(center.getX() + .5, center.getY() + .5, center.getZ() + .5);
        var type = Nadir.system(body.getLevel(), SubLevelContainer.getContainer(body.getLevel())).typeOf(body);
        int radius = type.width() / 2;
        // Level the test course only, so mountains and trees do not obstruct
        // the constant forward input when exercising all four corners.
        var original = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        if (type == EARTH) {
            for (int y = -radius - 3; y <= radius + 3; y++) for (int z = -radius - 3; z <= radius + 3; z++) {
                int distance = Math.max(Math.abs(y), Math.abs(z)) - radius;
                if (distance < 0) continue;
                for (int x = -2; x <= 2; x++) {
                    var at = center.offset(x, y, z);
                    original.put(at, body.getLevel().getBlockState(at));
                    body.getLevel().setBlock(at, (distance == 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2 | 16);
                }
            }
            checkContacts(body, center.above(radius), start, radius);
        }
        start.y += type.width() * .5 + SurfaceWalker.RADIUS;
        var walker = stand(body, start);
        var faces = EnumSet.noneOf(Direction.class);
        int supported = 0;
        for (int i = 0; i < type.width() * 26; i++) {
            check(walker.travel(player, new Vec3(0, 0, 1), false), "Left " + type + " at " + i);
            var surface = PlanetAtlas.near(player);
            check(surface != null && surface.body() == body && surface.altitude() < .7,
                    "Detached " + type + " step " + i + " " + surface);
            faces.add(PlanetAtlas.normal(surface.local()));
            if (player.onGround()) supported++;
        }
        check(faces.size() == 4 && supported > type.width() * 16, "Walk " + type + " " + faces + " supported " + supported);
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(null);
        original.forEach((at, state) -> body.getLevel().setBlock(at, state, 2 | 16));
        System.out.println("PLANETS_WALK " + type + " " + faces + " supported=" + supported);
    }

    private static void checkContacts(ServerSubLevel body, BlockPos floor, Vector3d origin, int radius) {
        var player = FakePlayerFactory.getMinecraft(body.getLevel());
        var level = body.getLevel();
        var wall = floor.above().south();
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), 2 | 16);
        var walker = stand(body, new Vector3d(origin).add(0, radius + .8, 0));
        for (int i = 0; i < 60; i++) {
            check(walker.travel(player, new Vec3(0, 0, 1), false), "Lost surface at wall");
            var local = PlanetAtlas.near(player).local();
            if (i > 3) check(player.onGround() && Math.abs(local.z - .2) < 1e-5
                    && Math.abs(local.y - radius - .8) < 1e-5, "Wall jitter " + local);
        }
        player.setPose(Pose.CROUCHING);
        float standing = player.getDimensions(Pose.STANDING).height();
        check(SurfaceWalker.fits(player, PlanetAtlas.near(player), standing), "Wall blocked standing");
        var slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        level.setBlock(floor.above(2), slab, 2 | 16);
        check(!SurfaceWalker.fits(player, PlanetAtlas.near(player), standing), "Stood through low ceiling");
        level.setBlock(floor.above(2), Blocks.AIR.defaultBlockState(), 2 | 16);
        player.setPose(Pose.STANDING);
        level.setBlock(wall, Blocks.AIR.defaultBlockState(), 2 | 16);
        for (double offset : new double[]{-.25, 0, .12, .21}) {
            double height = offset <= 0 ? .3 : Math.sqrt(.09 - offset * offset);
            var foot = new Vector3d(origin).add(0, radius + .5 + height, radius + .5 + offset);
            walker = stand(body, foot);
            var initial = PlanetAtlas.near(player).local();
            for (int i = 0; i < 60; i++) {
                check(walker.travel(player, Vec3.ZERO, false), "Lost surface at edge");
                var local = PlanetAtlas.near(player).local();
                check(player.onGround() && local.distance(initial) < 1e-4,
                        "Edge drift at " + offset + " tick " + i + " distance " + local.distance(initial));
            }
        }
        System.out.println("PLANETS_STABLE_CONTACTS");
    }

    private static SurfaceWalker stand(ServerSubLevel body, Vector3d foot) {
        var player = FakePlayerFactory.getMinecraft(body.getLevel());
        var world = body.logicalPose().transformPosition(new Vector3d(foot));
        var look = body.logicalPose().orientation().transform(new Vector3d(0, 0, 1));
        player.moveTo(world.x, world.y - SurfaceWalker.RADIUS, world.z,
                (float) Math.toDegrees(Math.atan2(-look.x, look.z)), (float) -Math.toDegrees(Math.asin(look.y)));
        player.setSpeed(.1f);
        player.setDeltaMovement(Vec3.ZERO);
        player.setOnGround(true);
        return new SurfaceWalker();
    }
}
