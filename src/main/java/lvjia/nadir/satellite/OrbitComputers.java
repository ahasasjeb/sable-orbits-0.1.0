package lvjia.nadir.satellite;

import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.IComputerSystem;
import dan200.computercraft.api.lua.ILuaAPI;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.compat.cc.LuaText;
import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.imaging.SatelliteCamera;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.universe.SolarSystem;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Physical access is rechecked for each call, including after moves and dimension changes. */
public final class OrbitComputers implements ILuaAPI {
    private final IComputerSystem computer;

    public static void register() {
        ComputerCraftAPI.registerAPIFactory(OrbitComputers::new);
        ComputerCraftAPI.registerAPIFactory(SatelliteRadio::new);
    }

    OrbitComputers(IComputerSystem computer) {
        this.computer = computer;
    }

    @Override public String[] getNames() { return new String[]{"orbit"}; }

    private static Access lookup(IComputerSystem computer) {
        var level = computer.getLevel();
        if (!Nadir.isSpace(level) || !(Sable.HELPER.getContaining(level, computer.getPosition())
                instanceof ServerSubLevel body) || body.isRemoved() || body.getMassTracker().isInvalid()) return null;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        var solar = Nadir.system(level, container);
        var flight = solar.computer(body.getUniqueId());
        return flight == null ? null : new Access(body, container, solar, flight);
    }

    static ServerSubLevel onboard(IComputerSystem computer) {
        var access = lookup(computer);
        return access == null ? null : access.body;
    }

    private record Access(ServerSubLevel body, ServerSubLevelContainer container, SolarSystem solar, Satellite flight) {
        SolarSystem.Contact self() throws LuaException {
            var self = solar.contact(container, flight.id());
            if (self == null) throw new LuaException("Satellite position unavailable");
            return self;
        }

        SolarSystem.Contact resolve(String name) throws LuaException {
            UUID id = null;
            try {
                if (name.length() == 36) {
                    id = UUID.fromString(name);
                } else {
                    Celestial type = Celestial.byId(name);
                    if (!type.fragment()) {
                        var target = solar.find(container, type);
                        if (target != null) id = target.getUniqueId();
                    }
                }
            } catch (IllegalArgumentException ignored) {
                // Unknown names and malformed UUIDs use the same error as unloaded contacts.
            }
            var contact = solar.contact(container, id);
            if (contact == null) throw new LuaException("Unknown target. Use a named body or a contact UUID");
            return contact;
        }

        SolarSystem.Contact other(String name) throws LuaException {
            var target = resolve(name);
            if (target.id().equals(flight.craft)) throw new LuaException("Cannot target own satellite");
            return target;
        }
    }

    @Override public void update() {
        var access = lookup(computer);
        if (access != null) access.flight.connected(computer.getLevel().getGameTime());
    }

    private Access access() throws LuaException {
        var access = lookup(computer);
        if (access == null) throw new LuaException("Install this computer on a satellite");
        access.flight.connected(computer.getLevel().getGameTime());
        return access;
    }

    private Access manualControl() throws LuaException {
        var ship = access();
        if (ship.flight.plutoBerth != null) throw new LuaException("Pluto survey active; request plutoBerth(\"park\") first");
        if (ship.flight.onMission()) throw new LuaException("Landing mission in progress");
        return ship;
    }

    @LuaFunction(mainThread = true)
    public final boolean isOnboard() {
        return onboard(computer) != null;
    }

    private static void charge(Satellite flight, double joules) throws LuaException {
        if (!flight.spend(joules)) throw new LuaException("Battery low. Wait for sunlight");
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> power() throws LuaException {
        var f = access().flight;
        var power = f.power;
        return Map.ofEntries(Map.entry("charge", power.charge), Map.entry("capacity", PowerBus.CAPACITY),
                Map.entry("percent", 100 * power.charge / PowerBus.CAPACITY), Map.entry("generated", power.generated),
                Map.entry("draw", power.draw), Map.entry("panels", power.panels), Map.entry("eclipse", power.eclipse),
                Map.entry("flux", f.solarFlux), Map.entry("manufactured", f.owner != null),
                Map.entry("consumed", power.consumed), Map.entry("propulsionConsumed", power.propulsionConsumed));
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> panels() throws LuaException {
        var flight = access().flight;
        if (flight.owner == null) return Map.of("automatic", true);
        var left = flight.panels.left();
        var right = flight.panels.right();
        return Map.of("automatic", false, "left", Map.of("pitch", left.pitch(), "tilt", left.tilt()),
                "right", Map.of("pitch", right.pitch(), "tilt", right.tilt()));
    }

    @LuaFunction(mainThread = true)
    public final void panel(IArguments args) throws LuaException {
        var a = access();
        if (a.flight.owner == null) throw new LuaException(LuaText.encode("自然卫星自动追日"));
        String side = args.getString(0);
        if (!side.equals("left") && !side.equals("right") && !side.equals("both"))
            throw new LuaException(LuaText.encode("请选择 left、right 或 both"));

        SolarTracking.Angles left, right;
        if ("sun".equals(args.get(1))) {
            // Sample once. The panels keep these local angles until Lua issues another command.
            var sun = a.solar.sun(a.container);
            if (sun == null) throw new LuaException(LuaText.encode("无法定位太阳"));
            var pose = a.body.logicalPose();
            var direction = Nadir.center(sun).sub(Celestial.center(a.body, pose));
            pose.orientation().transformInverse(direction);
            left = SolarTracking.aim(direction.add(1, -SolarTracking.OFFSET, 0, new Vector3d()));
            right = SolarTracking.aim(direction.add(-1, -SolarTracking.OFFSET, 0, new Vector3d()));
        } else {
            double pitch = args.getFiniteDouble(1);
            double tilt = args.optFiniteDouble(2, 0);
            if (Math.abs(pitch) > 180 || Math.abs(tilt) > 90)
                throw new LuaException(LuaText.encode("俯仰角范围 -180 到 180，倾角范围 -90 到 90"));
            left = right = new SolarTracking.Angles((float) pitch, (float) tilt);
        }
        if (side.equals("left")) right = a.flight.panels.right();
        if (side.equals("right")) left = a.flight.panels.left();
        var next = new SolarTracking.Panels(left, right);
        if (!next.equals(a.flight.panels)) {
            a.flight.panels = next;
            a.flight.dirty();
        }
    }

    // Report commanded geometry separately from measured motion, especially during transfer.
    @LuaFunction(mainThread = true)
    public final Map<String, Object> plan() throws LuaException {
        var a = access();
        var flight = a.flight;
        double mass = a.body.getMassTracker().getMass();
        var plan = new java.util.LinkedHashMap<String, Object>();
        plan.put("maxAcceleration", Math.min(16, StationKeeping.MAX_FORCE / mass));
        plan.put("maxCruiseSpeed", CruiseProfile.MAX_SPEED);
        plan.put("deltaV", flight.power.charge / (PowerBus.JOULES_PER_IMPULSE * mass));
        if (flight.mission.equals("rendezvous") || flight.mission.equals("waypoint"))
            plan.put("cruiseSpeed", flight.speed);
        var host = a.solar.contact(a.container, flight.target);
        if (host == null || host.type().equals("ship") || host.type().equals("satellite")) return plan;
        double rate = StationKeeping.rate(Celestial.byId(host.type()), host.mass(), mass, flight.radius);
        double radius = StationKeeping.orbitRadius(flight.radius, flight.eccentricity, flight.phase);
        plan.put("target", host.id().toString());
        plan.put("periapsis", flight.radius * (1 - flight.eccentricity));
        plan.put("apoapsis", flight.radius * (1 + flight.eccentricity));
        plan.put("referenceRadius", radius);
        plan.put("radialError", a.self().center().distance(host.center()) - radius);
        if (rate > 0) plan.put("period", Math.TAU / rate);
        return plan;
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> relative(String name) throws LuaException {
        var a = access();
        var contact = a.other(name);
        var self = a.self();
        var center = self.center();
        var delta = contact.center().sub(center, new Vector3d());
        var velocity = contact.velocity().sub(self.velocity(), new Vector3d());
        double distance = delta.length();
        double projection = -delta.dot(velocity);
        double approach = projection / Math.max(1e-9, distance);
        double closest = Math.clamp(projection / Math.max(1e-9, velocity.lengthSquared()), 0, 120);
        a.solar.sight.sample(a.solar, a.container);
        return Map.of("delta", vector(delta), "velocity", vector(velocity), "distance", distance,
                "closingSpeed", approach, "closestTime", closest,
                "closestDistance", delta.fma(closest, velocity, new Vector3d()).length(),
                "visible", a.solar.sight.clear(center, contact.center(), contact.id()));
    }

    private static Map<String, Double> vector(Vector3d v) {
        return Map.of("x", v.x, "y", v.y, "z", v.z);
    }

    private static Map<String, Object> describe(SolarSystem.Contact c, Vector3d center) {
        return Map.of("id", c.id().toString(), "type", c.type(), "position", vector(c.center()),
                "velocity", vector(c.velocity()), "mass", c.mass(), "radius", c.radius(),
                "distance", center.distance(c.center()));
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> telemetry() throws LuaException {
        var a = access();
        Satellite f = a.flight;
        var body = a.body;
        var pose = body.logicalPose().orientation();
        var pipeline = a.container.physicsSystem().getPipeline();
        var self = a.self();
        var center = self.center();
        var host = a.solar.contact(a.container, f.target);
        var sun = a.solar.sun(a.container);
        var p = f.proximity;
        return Map.ofEntries(Map.entry("tick", computer.getLevel().getGameTime()), Map.entry("sampleTick", f.sampleTick),
                Map.entry("id", f.craft.toString()), Map.entry("position", vector(center)),
                Map.entry("eye", vector(SatelliteCamera.eye(body))),
                Map.entry("velocity", vector(self.velocity())), Map.entry("orbital", OrbitalSpace.active(body)),
                Map.entry("spin", vector(pipeline.getAngularVelocity(body, new Vector3d()))),
                Map.entry("forward", vector(pose.transform(new Vector3d(0, 0, -1)))),
                Map.entry("up", vector(pose.transform(new Vector3d(0, 1, 0)))),
                Map.entry("mass", body.getMassTracker().getMass()), Map.entry("gravity", vector(f.acceleration)),
                Map.entry("force", vector(f.lastForce)), Map.entry("jets", f.jets()),
                Map.entry("maxForce", StationKeeping.MAX_FORCE), Map.entry("mode", f.mode()),
                Map.entry("attitude", f.attitude), Map.entry("avoidance", f.avoid),
                Map.entry("destination", f.destination == null ? "" : f.destination.toString()),
                Map.entry("target", host == null ? "" : host.id().toString()),
                Map.entry("altitude", host == null ? -1 : center.distance(host.center()) - host.radius()),
                Map.entry("radius", f.radius), Map.entry("phase", Math.toDegrees(f.phase)),
                Map.entry("inclination", Math.toDegrees(f.inclination)), Map.entry("node", Math.toDegrees(f.node)),
                Map.entry("eccentricity", f.eccentricity), Map.entry("solarFlux", f.solarFlux),
                Map.entry("sun", vector(sun == null ? new Vector3d() : Nadir.center(sun).sub(center))),
                Map.entry("hazard", p.threat == null ? Map.of() : Map.of("id", p.threat.toString(),
                        "seconds", p.eta, "clearance", p.clearance, "escape", vector(p.escape))));
    }

    @LuaFunction(mainThread = true)
    public final List<Map<String, Object>> history() throws LuaException {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var sample : access().flight.recorder) {
            rows.add(Map.of("tick", sample.tick(), "position", vector(sample.position()),
                    "velocity", vector(sample.velocity()), "mass", sample.mass(), "solarFlux", sample.flux(),
                    "mode", sample.mission(), "jets", sample.jets(), "hazard", sample.hazard()));
        }
        return rows;
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> inspect(String name) throws LuaException {
        var a = access();
        var contact = a.resolve(name);
        var center = a.self().center();
        var info = new java.util.LinkedHashMap<>(describe(contact, center));
        if (!contact.type().equals("ship")) {
            var type = Celestial.byId(contact.type());
            if (type.diameter() > 0) {
                info.put("diameterKm", type.diameter() * OrbitMath.KM_PER_BLOCK);
                info.put("rotationDays", type.rotationDays());
                info.put("obliquityDegrees", type.obliquityDegrees());
                if (type != Celestial.SUN) {
                    info.put("j2000", Map.of("axisKm", type.semiMajorAxisKm(), "eccentricity", type.eccentricity(),
                            "inclinationDegrees", type.inclinationDegrees(), "periodDays", type.orbitalPeriodDays()));
                }
                info.put("surfaceGravity", type.surfaceGravityRatio());
                if (type.side > 0) {
                    var planet = a.solar.find(a.container, type);
                    var position = center.sub(contact.center(), new Vector3d());
                    planet.logicalPose().orientation().transformInverse(position);
                    var face = PlanetAtlas.normal(position);
                    boolean planetary = PlanetaryWorld.isSurface(planet.getLevel());
                    double kmPerBlock = planetary ? Celestial.TERRAIN_KM : OrbitMath.KM_PER_BLOCK;
                    double width = planetary ? type.width() : type.side;
                    double height = Math.abs(position.get(position.maxComponent())) - width * .5;
                    double altitude = height * kmPerBlock;
                    var air = planetary ? Atmosphere.terrain(type, height) : Atmosphere.atAltitude(type, altitude);
                    info.put("surface", Map.of("face", face.getName(), "width", width,
                            "kmPerBlock", kmPerBlock, "altitudeKm", altitude,
                            "layer", air.layer().name().toLowerCase(java.util.Locale.ROOT),
                            "pressureBar", air.pressureBar(), "relativeDensity", air.density()));
                }
                info.put("gravityRange", type.gravityRange());
                info.put("escapeSpeed", type.escapeSpeed(contact.mass(), (double) info.get("distance")));
            }
        }
        var orientation = a.body.logicalPose().orientation();
        info.put("opticalCenter", vector(a.solar.opticalCenter(a.container, contact)));
        info.put("camera", Map.of("tick", a.container.getLevel().getGameTime(),
                "eye", vector(SatelliteCamera.eye(a.body)), "forward", vector(orientation.transform(new Vector3d(0, 0, -1))),
                "up", vector(orientation.transform(new Vector3d(0, 1, 0))), "right", vector(orientation.transform(new Vector3d(1, 0, 0))),
                "spin", vector(a.container.physicsSystem().getPipeline().getAngularVelocity(a.body, new Vector3d()))));
        return info;
    }

    @LuaFunction(mainThread = true)
    public final List<Map<String, Object>> scan(IArguments args) throws LuaException {
        var a = access();
        double range = args.optFiniteDouble(0, 512);
        int offset = args.optInt(1, 0);
        if (range <= 0 || offset < 0) throw new LuaException("Expected positive range and non-negative offset");
        var center = a.self().center();
        double rangeSquared = range * range;
        List<Map<String, Object>> results = new ArrayList<>();
        for (var c : a.solar.readings().values()) {
            if (c.id().equals(a.flight.craft) || center.distanceSquared(c.center()) > rangeSquared || offset-- > 0) continue;
            results.add(describe(c, center));
            if (results.size() == 64) return results;
        }
        for (var rock : a.solar.dormant()) {
            if (center.distanceSquared(rock.position()) > rangeSquared
                    || a.solar.readings().containsKey(rock.id()) || offset-- > 0) continue;
            results.add(describe(a.solar.contact(a.container, rock.id()), center));
            if (results.size() == 64) break;
        }
        return results;
    }

    /** Stock-kit fixed Minecraft berths. No material IDs, image bearings or arbitrary destinations. */
    @LuaFunction(mainThread = true)
    public final Map<String,Object> plutoBerth(IArguments args) throws LuaException {
        var a = access();
        var action = args.optString(0, "status");
        if (a.flight.owner == null || a.flight.onMission()
                || (!"stopTransfer".equals(action) && !"park".equals(action) && !"status".equals(action) && !"widen".equals(action) && !PlutoBerth.stock(a.body)))
            throw new LuaException("Expected a stock Workshop satellite with an onboard computer");
        var f = a.flight;
        var pipeline = a.container.physicsSystem().getPipeline();
        var ctl = f.plutoBerth;
        if ("transfer".equals(action)) {
            if (ctl!=null || f.ownsPlutoTransfer(f.plutoTransferLease) || f.mission.equals("freefall"))
                throw new LuaException("Pluto transfer unavailable or released");
            var self=a.self();
            var pluto=a.other("pluto");
            // Same economy cruise and flight command as fly("rendezvous","pluto");
            // retain its receipt solely for safe handoff/abort from this program.
            double speed=defaultCruise(self,pluto.center(),pluto.velocity(),self.radius()+pluto.radius()+2,f.power.charge-1);
            charge(f,4); // avoidance + normal rendezvous
            f.avoid=true;
            applyFlight(a,self,"rendezvous",pluto.id(),null,0,speed);
            f.plutoTransferLease=UUID.randomUUID().toString();
            return Map.of("stage","transfer","lease",f.plutoTransferLease);
        }
        if ("stopTransfer".equals(action)) {
            if (!f.ownsPlutoTransfer(args.getString(1))) return Map.of("stage","released");
            return Map.of("stage",f.enterFreefall()?"cutoff":"released");
        }
        // Ordinary manual calls need no lease. The ROM always supplies its own
        // transient generation; check it atomically with every observation/order.
        int tokenArg=switch(action) {
            case "move" -> 4; case "still" -> 2;
            case "status", "sample", "dock", "park", "widen" -> 1;
            default -> -1;
        };
        if (tokenArg>=0 && args.count()>tokenArg) {
            String lease=args.getString(tokenArg);
            if (action.equals("status") && f.ownsPlutoTransfer(lease)) return Map.of("stage","transfer");
            boolean active=ctl!=null && ctl.lease.equals(lease);
            boolean parked=ctl==null && f.plutoParking && lease.equals(f.plutoParkingLease);
            if (!active && !(parked && (action.equals("status") || action.equals("widen")))) {
                if (action.equals("status") || action.equals("widen")) return Map.of("stage","released");
                throw new LuaException("Survey released");
            }
        }
        if ("status".equals(action)) return ctl == null ? Map.of("stage", f.ownsPlutoTransfer(f.plutoTransferLease)?"transfer":"idle") : ctl.status(a.body, pipeline);
        if ("widen".equals(action)) {
            if (!f.plutoParking || !f.mission.equals("orbit")) return Map.of("stage","released");
            var pluto = a.other("pluto");
            var moon = a.other("charon");
            return Map.of("stage",PlutoBerth.widenIfCurrent(f,pluto.id(),
                    pluto.center().distance(moon.center())+moon.radius()+12));
        }
        boolean survey="survey".equals(action) || "surveyArrive".equals(action);
        if ("sample".equals(action) || "still".equals(action)) {
            if (ctl==null) throw new LuaException("Survey released");
            boolean moving="sample".equals(action);
            int fov=moving?PlutoSurvey.FOV:args.getInt(1);
            if (!moving && fov!=44 && fov!=54 && fov!=64) throw new LuaException("Expected a review field of view");
            if (!ctl.ready(a.body,pipeline,moving)) return Map.of("stage","wait");
            double cost=exposureCost(f,PlutoSurvey.SIZE,PlutoSurvey.SIZE);
            try {
                int id=f.camera.capture(a.solar,a.container,a.body,CameraFrame.Band.OPTICAL,PlutoSurvey.SIZE,PlutoSurvey.SIZE,fov);
                charge(f,cost);
                return ctl.exposure(a.body,pipeline,moving,id,fov);
            } catch (IllegalArgumentException e) { throw new LuaException(e.getMessage()); }
        }
        if (survey || "select".equals(action) || "arrive".equals(action) || "move".equals(action)) {
            if (survey && (ctl!=null || f.mission.equals("freefall"))) throw new LuaException("Survey unavailable or released");
            if ("surveyArrive".equals(action) && !f.ownsPlutoTransfer(args.getString(1)))
                throw new LuaException("Rendezvous released");
            if (("arrive".equals(action) || "surveyArrive".equals(action)) && (ctl!=null || !f.mission.equals("rendezvous")
                    || !a.other("pluto").id().equals(f.destination))) throw new LuaException("Rendezvous released");
            // Moving an existing survey never reacquires a berth released by
            // a simultaneous emergency cutoff, even between two CC calls.
            if ("move".equals(action) && ctl == null) throw new LuaException("Survey released");
            if (ctl == null) {
                var pluto = a.solar.find(a.container, Celestial.PLUTO);
                var charon = a.solar.find(a.container, Celestial.CHARON);
                if (pluto == null || charon == null) throw new LuaException("Pluto and Charon must be present");
                int width = lvjia.nadir.world.PlanetaryWorld.isSurface(pluto.getLevel())
                        ? Celestial.PLUTO.width() : (int) Math.round(Celestial.PLUTO.side);
                ctl = new PlutoBerth(pluto, charon, width/2);
            }
            String error;
            if (survey) error=ctl.startSurvey(a.body,pipeline);
            else {
                var face=net.minecraft.core.Direction.byName(args.getString(1));
                if (face==null) throw new LuaException("Expected up, down, north, south, east or west");
                error=ctl.select(a.body,pipeline,face,args.getInt(2),args.getInt(3));
            }
            if (error != null) throw new LuaException(error);
            if (f.plutoBerth == null) {
                f.resume();
                f.releasePlutoLease();
                f.mission = "coast"; f.attitude = "level"; f.tracking = null; f.avoid = true;
                f.decide(a.solar,a.container,a.self());
                f.plutoBerth = ctl;
            }
        } else if (ctl == null) throw new LuaException("No current survey berth");
        else if ("dock".equals(action)) {
            if (f.power.charge < 2200) throw new LuaException("Insufficient reserve for descent and ascent");
            var error=ctl.dock(a.body,pipeline);
            if (error != null) throw new LuaException(error);
        } else if ("park".equals(action)) {
            ctl.park(a.body.getLevel().getGameTime(),"return requested");
        } else throw new LuaException("Expected status, transfer, stopTransfer, survey, surveyArrive, sample, still, select, arrive, move, dock, park or widen");
        return ctl.status(a.body,pipeline);
    }

    @LuaFunction(mainThread = true)
    public final void setOrbit(IArguments args) throws LuaException {
        var a = manualControl();
        var target = a.other(args.getString(0));
        double axis = args.getFiniteDouble(1);
        double phase = angle(args, 2), inclination = angle(args, 3), node = angle(args, 4);
        double e = args.optFiniteDouble(5, StationKeeping.DEFAULT_ECCENTRICITY);
        if (target.type().equals("ship") || target.type().equals("satellite")) throw new LuaException("Expected a natural orbit target");
        int minimum = Math.max(6, (int) Math.ceil(target.radius()) + 3);
        if (axis > StationKeeping.MAX_RADIUS || e <= 0 || e > 0.85 || axis * (1 - e) < minimum)
            throw new LuaException("Expected periapsis >= " + minimum + ", axis <= " + StationKeeping.MAX_RADIUS + " and 0 < e <= 0.85");
        charge(a.flight, 12);
        a.flight.configure(target.id(), axis, phase);
        a.flight.inclination = inclination;
        a.flight.node = node;
        a.flight.eccentricity = e;
    }

    private static double angle(IArguments args, int i) throws LuaException {
        return Math.toRadians(args.optFiniteDouble(i, 0) % 360);
    }

    private static Vector3d vector(IArguments args, int first, double limit) throws LuaException {
        var v = new Vector3d(args.getFiniteDouble(first), args.getFiniteDouble(first + 1), args.getFiniteDouble(first + 2));
        if (v.lengthSquared() > limit * limit) throw new LuaException("Vector magnitude must be <= " + limit);
        return v;
    }

    private static double defaultCruise(SolarSystem.Contact self, Vector3d end, Vector3d endVelocity,
                                        double clearance, double charge) {
        var leg = end.sub(self.center(), new Vector3d());
        double range = leg.length();
        double along = leg.dot(self.velocity()) - (endVelocity == null ? 0 : leg.dot(endVelocity));
        return CruiseProfile.automatic(self.mass(), Math.max(0, range - clearance), range > 0 ? along / range : 0, charge);
    }

    @LuaFunction(mainThread = true)
    public final void fly(IArguments args) throws LuaException {
        String mode = args.getString(0);
        if (mode.equals("freefall")) {
            // Check the preserved Earth mission interlock on the controller,
            // but do not require an active berth, a target, or even one joule.
            if (!access().flight.enterFreefall()) throw new LuaException("Landing mission in progress");
            return;
        }
        var a = manualControl();
        var f = a.flight;
        var self = a.self();
        if (mode.equals("orbit") && f.target == null) throw new LuaException("Call setOrbit first");
        Vector3d command = null;
        double duration = 0;
        UUID destination = null;
        double speed = 0;
        switch (mode) {
            case "orbit", "coast" -> { }
            case "impact", "rendezvous" -> {
                var other = a.other(args.getString(1));
                destination = other.id();
                speed = args.optFiniteDouble(2, mode.equals("rendezvous") ? defaultCruise(self, other.center(),
                        other.velocity(), self.radius() + other.radius() + 2, f.power.charge) : 12);
            }
            case "waypoint" -> {
                command = vector(args, 1, 30000000);
                speed = args.optFiniteDouble(4, defaultCruise(self, command, null, 0, f.power.charge));
            }
            case "velocity" -> command = vector(args, 1, CruiseProfile.MAX_SPEED);
            case "hold" -> {
                command = Nadir.center(a.body);
                mode = "waypoint";
                speed = 12;
            }
            case "burn", "localBurn" -> {
                double seconds = args.getFiniteDouble(4);
                if (seconds < 0.05 || seconds > 60) throw new LuaException("Expected 0.05..60 seconds");
                command = vector(args, 1, StationKeeping.MAX_FORCE);
                duration = seconds;
            }
            default -> throw new LuaException("Unknown flight mode");
        }
        int limit = mode.equals("impact") ? CruiseProfile.LOCAL_CONTROL_LIMIT : CruiseProfile.MAX_SPEED;
        if ((destination != null || mode.equals("waypoint")) && (speed <= 0 || speed > limit))
            throw new LuaException("Expected speed in (0," + limit + "]");
        charge(f, 3);
        applyFlight(a,self,mode,destination,command,duration,speed);
    }

    private static void applyFlight(Access a, SolarSystem.Contact self,String mode,UUID destination,Vector3d command,
                                    double duration,double speed) {
        var f=a.flight;
        f.releasePlutoLease(); // A new accepted pilot order owns the trajectory, even if later switched back.
        if (command != null) f.command.set(command);
        f.burnSeconds = duration;
        f.speed = speed;
        f.destination = destination;
        f.mission = mode;
        f.decide(a.solar, a.container, self);
    }

    @LuaFunction(mainThread = true)
    public final void attitude(IArguments args) throws LuaException {
        var a = manualControl();
        String mode = args.getString(0);
        Vector3d pointing = null;
        UUID tracking = null;
        switch (mode) {
            case "free", "damp", "level" -> { }
            case "rate" -> pointing = vector(args, 1, 1);
            case "track" -> tracking = a.other(args.getString(1)).id();
            case "point" -> {
                var direction = vector(args, 1, 30000000);
                if (direction.lengthSquared() < 1e-9) throw new LuaException("Expected nonzero direction");
                pointing = direction;
            }
            default -> throw new LuaException("Unknown attitude mode");
        }
        charge(a.flight, 2);
        a.flight.releasePlutoLease();
        if (pointing != null) a.flight.pointing.set(pointing);
        a.flight.attitude = mode;
        a.flight.tracking = tracking;
    }

    @LuaFunction(mainThread = true)
    public final void setAvoidance(boolean enabled) throws LuaException {
        var f = manualControl().flight;
        charge(f, 1);
        f.releasePlutoLease();
        f.avoid = enabled;
    }

    private static double exposureCost(Satellite flight, int width, int height) throws LuaException {
        double cost = 15 + width * (double) height / 10000;
        if (cost > flight.power.charge) throw new LuaException("Not enough charge for this exposure");
        return cost;
    }

    @LuaFunction(mainThread = true)
    public final int telescope(IArguments args) throws LuaException {
        var a = access();
        int size = args.optInt(1, 512);
        if (size < 1 || size > 3456) throw new LuaException("Expected a square image size of 1..3456");
        double cost = exposureCost(a.flight, size, size);
        try {
            var type = Celestial.byId(args.getString(0));
            int id = a.flight.camera.telescope(a.solar, a.container, a.body, type, size);
            charge(a.flight, cost);
            return id;
        } catch (IllegalArgumentException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final int capture(IArguments args) throws LuaException {
        var a = access();
        CameraFrame.Band band;
        try {
            band = CameraFrame.Band.valueOf(args.optString(0, "optical").toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LuaException("Choose optical, infrared, ultraviolet or depth");
        }
        try {
            int w = args.optInt(1, 640), h = args.optInt(2, 360);
            double cost = exposureCost(a.flight, w, h);
            var name = args.optString(4);
            Vector3d target = name.isPresent() ? a.solar.opticalCenter(a.container, a.other(name.get())) : null;
            int id = a.flight.camera.capture(a.solar, a.container, a.body, band, w, h, args.optFiniteDouble(3, 60), target);
            charge(a.flight, cost);
            return id;
        } catch (IllegalArgumentException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final Map<String, Object> photo(int id) throws LuaException {
        try {
            return access().flight.camera.status(id);
        } catch (IllegalArgumentException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final byte[] readPixels(int id, int x, int y, int w, int h) throws LuaException {
        try {
            return access().flight.camera.readPixels(id, x, y, w, h);
        } catch (IllegalArgumentException e) {
            throw new LuaException(e.getMessage());
        }
    }

    @LuaFunction(mainThread = true)
    public final byte[] readPhoto(int id, int chunk) throws LuaException {
        try {
            return access().flight.camera.read(id, chunk);
        } catch (IllegalArgumentException e) {
            throw new LuaException(e.getMessage());
        }
    }
}
