package lvjia.nadir.fleet;

import com.mojang.logging.LogUtils;
import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.compat.cc.LuaText;
import lvjia.nadir.satellite.Proximity;
import lvjia.nadir.thruster.ThrusterBlock;
import lvjia.nadir.thruster.ThrusterEntity;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** ComputerCraft runs a real, editable /startup.lua. Never apply velocity directly. */
public final class FleetComputer implements ILuaAPI {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Map<String, Double> NO_ESCAPE = Map.of("x", 0d, "y", 0d, "z", 0d);
    private final IComputerSystem computer;
    private Proximity sweep;

    private FleetComputer(IComputerSystem computer) {
        this.computer = computer;
    }

    static void register() {
        ComputerCraftAPI.registerAPIFactory(FleetComputer::new);
    }

    static void boot(ServerSubLevel body, FleetRoute route) {
        var at = body.getPlot().getCenterBlock();
        if (!(body.getLevel().getBlockEntity(at) instanceof AbstractComputerBlockEntity block)) return;
        block.setLabel((route.formation() == 0 ? "Ship " : "Fleet ") + route.number());
        var computer = block.createServerComputer();
        try (var code = FleetComputer.class.getResourceAsStream("/lvjia/nadir/pilot.lua")) {
            if (code == null) throw new IOException("Missing pilot.lua");
            var disk = computer.createRootMount();
            if (disk.exists("startup.lua")) throw new IOException("Refusing to replace existing startup.lua");
            String config = "local avoid = " + route.avoids() + "\nlocal gain = "
                    + (route.formation() == 0 ? 0.5 + route.speed() * 0.2 : 0.8) + "\n"
                    + "local mission = \"" + route.mission().name().toLowerCase(Locale.ROOT) + "\"\n"
                    + "local speed = " + route.speed() + "\n"
                    + "local ports = {\"" + route.primary().id() + "\""
                    + (route.second() == null ? "" : ", \"" + route.second().id() + "\"") + "}\n"
                    + "local dwell = " + route.dwell() + "\n";
            ByteBuffer source = StandardCharsets.UTF_8.encode(config + new String(code.readAllBytes(), StandardCharsets.UTF_8));
            try (var file = disk.openFile("startup.lua", Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE))) {
                while (source.hasRemaining()) file.write(source);
            }
        } catch (IOException e) {
            LogUtils.getLogger().warn("Unable to install flight software on convoy {}", route.number(), e);
            return;
        }
        computer.turnOn();
    }

    @Override public String[] getNames() { return new String[]{"convoy"}; }

    private record Access(ServerSubLevel body, FleetRoute route) {
        ThrusterEntity engine(Direction facing) {
            var port = FleetHull.nozzle(body.getPlot().getCenterBlock(), route.size(), facing);
            if (body.getLevel().getBlockEntity(port) instanceof ThrusterEntity engine
                    && !engine.creative() && engine.getBlockState().getValue(ThrusterBlock.FACING) == facing) return engine;
            return null;
        }

        BarrelBlockEntity bunker() {
            var pos = FleetHull.bunker(body.getPlot().getCenterBlock(), route.size());
            return body.getLevel().getBlockEntity(pos) instanceof BarrelBlockEntity barrel ? barrel : null;
        }
    }

    private Access access() throws LuaException {
        var level = computer.getLevel();
        if (Nadir.isSpace(level)
                && Sable.HELPER.getContaining(level, computer.getPosition()) instanceof ServerSubLevel body
                && !body.isRemoved() && !body.getMassTracker().isInvalid()
                && body.getPlot().getCenterBlock().equals(computer.getPosition())) {
            var route = Fleet.get(level).route(body);
            if (route != null) return new Access(body, route);
        }
        throw new LuaException("Use the flight console of a generated ship");
    }

    private static Map<String, Double> xyz(Vector3d v) {
        return Map.of("x", v.x, "y", v.y, "z", v.z);
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> fix(IArguments args) throws LuaException {
        Access a = access();
        var level = computer.getLevel();
        var container = SubLevelContainer.getContainer(level);
        var solar = Nadir.system(level, container);
        var route = a.route;
        String name = args.optString(1, route.primary().id());
        Celestial port;
        try {
            port = Celestial.byId(name);
        } catch (IllegalArgumentException e) {
            throw new LuaException("Unknown destination: " + name);
        }
        String mode = args.optString(2, "orbit");
        if (!mode.equals("orbit") && !mode.equals("transfer") && !mode.equals("impact"))
            throw new LuaException("Expected orbit, transfer or impact");
        long tick = level.getGameTime();
        double cruise = args.optFiniteDouble(4, route.speed());
        if (cruise <= 0 || cruise > 48) throw new LuaException(LuaText.encode("速度须大于 0 且不超过 48"));
        double angle = args.optFiniteDouble(3, route.angle(tick, cruise));
        var primary = solar.find(container, port);
        if (primary == null || primary.getMassTracker().isInvalid()) throw new LuaException("Patrol primary unavailable");
        var physics = container.physicsSystem().getPipeline();
        var center = Nadir.center(a.body);
        var motion = physics.getLinearVelocity(a.body, new Vector3d());
        var escape = NO_ESCAPE;
        if (args.optBoolean(0, route.avoids())) {
            if (sweep == null) sweep = new Proximity();
            var radius = HullEnvelope.radius(a.body.getPlot().getBoundingBox(),
                    a.body.getMassTracker().getCenterOfMass(), a.route.size().halfLength + 3);
            sweep.reset(center, motion, radius);
            var targetOffset = new Vector3d();
            for (var other : container.getAllSubLevels()) {
                if (other == a.body || other.isRemoved() || (other == primary && mode.equals("impact"))) continue;
                OrbitalSpace.global(other, targetOffset.zero());
                if (!HullEnvelope.withinScan(other.boundingBox(), center, targetOffset, radius)) continue;
                var contact = solar.contact(container, other.getUniqueId());
                if (contact != null) sweep.check(contact.id(), contact.center(), contact.velocity(), contact.radius());
            }
            if (sweep.escape.lengthSquared() > 0) escape = xyz(sweep.escape);
        }
        var target = Nadir.center(primary);
        var velocity = physics.getLinearVelocity(primary, new Vector3d());
        if (mode.equals("transfer")) {
            // Approach the near side of the destination orbit, then join it at the arrival angle.
            var relative = center.sub(target, new Vector3d()).rotateX(-route.tilt());
            angle = route.meanAtBearing(Math.atan2(relative.z, relative.x));
            target.add(route.offsetAt(angle));
        } else if (!mode.equals("impact")) {
            target.add(route.offsetAt(angle));
            velocity.add(route.tangentAt(angle, cruise));
        }
        var fix = new LinkedHashMap<String, Object>();
        fix.put("number", route.number());
        fix.put("size", route.size().name());
        fix.put("primary", port.id());
        fix.put("position", xyz(center));
        fix.put("velocity", xyz(motion));
        fix.put("target", xyz(target));
        fix.put("targetVelocity", xyz(velocity));
        fix.put("escape", escape);
        fix.put("mass", a.body.getMassTracker().getMass());
        fix.put("angle", angle);
        fix.put("rate", route.direction() * cruise / route.radius());
        return fix;
    }

    /** Launch records, independent of subsequent changes to the crew or startup program. */
    @LuaFunction(mainThread = true)
    public final Map<String, Object> manifest() throws LuaException {
        Access a = access();
        var data = a.body.getUserDataTag();
        String pilot = data.hasUUID(FleetHull.PILOT) ? data.getUUID(FleetHull.PILOT).toString() : "";
        var result = new LinkedHashMap<String, Object>(Map.of("ship", a.body.getUniqueId().toString(), "pilot", pilot,
                "number", a.route.number(), "size", a.route.size().name(), "primary", a.route.primary().id(),
                "radius", a.route.radius(), "speed", a.route.speed(), "phase", Math.toDegrees(a.route.phase()),
                "tilt", Math.toDegrees(a.route.tilt()), "avoid", a.route.avoids()));
        result.put("mission", a.route.mission().name().toLowerCase(Locale.ROOT));
        result.put("direction", a.route.direction());
        result.put("weave", a.route.weave());
        result.put("formation", a.route.formation());
        if (a.route.second() != null) result.put("second", a.route.second().id());
        return result;
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> fuel() throws LuaException {
        Access a = access();
        var levels = new LinkedHashMap<String, Object>();
        for (Direction face : DIRECTIONS) {
            ThrusterEntity engine = a.engine(face);
            if (engine == null) continue;
            levels.put(face.getName(), Map.of("id", engine.id(), "lava", engine.tank.getFluidAmount(),
                    "power", engine.output(), "rpm", engine.getSpeed()));
        }
        var barrel = a.bunker();
        levels.put("reserve", barrel == null ? 0 : barrel.countItem(Items.LAVA_BUCKET));
        return levels;
    }

    private static void refuel(ThrusterEntity engine, BarrelBlockEntity barrel) {
        if (barrel == null) return;
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            if (barrel.getItem(i).is(Items.LAVA_BUCKET) && engine.fillBucket()) {
                barrel.setItem(i, new ItemStack(Items.BUCKET));
                return;
            }
        }
    }

    /** Desired world force in N. Output expires automatically if the pilot stops. */
    @LuaFunction(mainThread = true)
    public final void burn(IArguments args) throws LuaException {
        Access a = access();
        var push = new Vector3d(args.getFiniteDouble(0), args.getFiniteDouble(1), args.getFiniteDouble(2));
        if (push.lengthSquared() > 1e12) throw new LuaException("Invalid force");
        a.body.logicalPose().transformNormalInverse(push);
        BarrelBlockEntity barrel = null;
        for (Direction face : DIRECTIONS) {
            ThrusterEntity engine = a.engine(face);
            if (engine == null || !engine.advanced) continue;
            double force = -(push.x * face.getStepX() + push.y * face.getStepY() + push.z * face.getStepZ());
            int power = Math.clamp(Math.round(100 * force / ThrusterEntity.MAX_FORCE), 0, 100);
            if (power > 0) {
                if (engine.tank.getFluidAmount() <= 1000) {
                    if (barrel == null) barrel = a.bunker();
                    refuel(engine, barrel);
                }
                engine.pulse(power, 20);
            } else if (engine.throttle() > 0) {
                engine.configure(0, engine.local());
            }
        }
    }
}
