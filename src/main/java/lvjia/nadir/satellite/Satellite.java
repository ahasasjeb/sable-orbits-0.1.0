package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.imaging.SatelliteCamera;
import lvjia.nadir.universe.BeltData;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.FragmentPieces;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.UUID;

/** One guidance computer per spacecraft. The Sable plot stores the actual build. */
public final class Satellite extends SavedData {
    private static final Direction[] NOZZLES = Direction.values();
    UUID craft;
    UUID target;
    double radius = StationKeeping.DEFAULT_AXIS;
    double phase;
    private final Vector3d position = new Vector3d();
    private final Vector3d velocity = new Vector3d();
    private final Vector3d gravity = new Vector3d();
    private final Vector3d force = new Vector3d();
    private final Vector3d scratch = new Vector3d();
    private int jets;
    private LandingMission landing;
    PlutoBerth plutoBerth; // Local CC survey controller; never re-arm on restart.
    String plutoParkingLease, plutoTransferLease;
    boolean plutoParking; // Only the verified handoff can arm periodic clearance checks.

    public LandingMission landing() { return landing; }
    public boolean onMission() { return landing != null && landing.active(); }
    String mode() { return plutoBerth != null ? "pluto_berth" : onMission() ? landing.mode() : mission; }

    void startLanding(LandingMission plan) {
        landing = plan;
        attitude = "level";
        tracking = null;
        resume();
        dirty();
    }

    public UUID id() { return craft; }
    public UUID target() { return target; }
    public double radius() { return radius; }
    public double eccentricity() { return eccentricity; }
    public SolarTracking.Panels panels() { return panels; }

    public void launch(UUID id, UUID earth, double axis) {
        if (craft != null && !craft.equals(id)) discardCamera();
        craft = id;
        configure(earth, axis, 0);
        inclination = StationKeeping.DEFAULT_INCLINATION;
    }

    public static Satellite get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(Satellite::new, Satellite::load, null),
                "sable_orbits_satellite");
    }

    static Satellite load(CompoundTag tag, HolderLookup.Provider registries) {
        Satellite flight = new Satellite();
        if (tag.hasUUID("craft")) flight.craft = tag.getUUID("craft");
        if (tag.hasUUID("target")) flight.target = tag.getUUID("target");
        flight.radius = Math.clamp(tag.getDouble("axis"), 6, StationKeeping.MAX_RADIUS);
        double phase = tag.getDouble("phase");
        if (Double.isFinite(phase)) flight.phase = phase % Math.TAU;
        flight.inclination = angle(tag, "inclination");
        flight.node = angle(tag, "node");
        double e = tag.getDouble("eccentricity");
        if (Double.isFinite(e)) flight.eccentricity = Math.clamp(e, 0, 0.85);
        flight.power.restore(tag.getDouble("charge"));
        if (tag.contains("landing")) flight.landing = LandingMission.load(tag.getCompound("landing"));
        if (tag.getBoolean("freefall") && !flight.onMission()) flight.cutControl("freefall");
        flight.camera.loadPrint(tag);
        if (tag.contains("panels")) {
            var data = tag.getCompound("panels");
            flight.panels = new SolarTracking.Panels(panel(data, "left"), panel(data, "right"));
        }
        return flight;
    }

    private static SolarTracking.Angles panel(CompoundTag data, String side) {
        float pitch = data.getFloat(side + "Pitch"), tilt = data.getFloat(side + "Tilt");
        if (!Float.isFinite(pitch) || !Float.isFinite(tilt)) return SolarTracking.FLAT;
        return new SolarTracking.Angles(Math.clamp(pitch, -180, 180), Math.clamp(tilt, -90, 90));
    }

    private static double angle(CompoundTag tag, String key) {
        double angle = tag.getDouble(key);
        return Double.isFinite(angle) ? angle % Math.TAU : 0;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (craft != null) tag.putUUID("craft", craft);
        if (target != null) tag.putUUID("target", target);
        tag.putDouble("axis", radius);
        tag.putDouble("phase", phase);
        tag.putDouble("inclination", inclination);
        tag.putDouble("node", node);
        tag.putDouble("eccentricity", eccentricity);
        tag.putDouble("charge", power.charge);
        if (mission.equals("freefall")) tag.putBoolean("freefall", true);
        else tag.remove("freefall");
        if (landing != null) tag.put("landing", landing.save());
        var print = camera.printable();
        if (print != null) tag.put("print", print);
        if (owner != null) {
            var data = new CompoundTag();
            data.putFloat("leftPitch", panels.left().pitch());
            data.putFloat("leftTilt", panels.left().tilt());
            data.putFloat("rightPitch", panels.right().pitch());
            data.putFloat("rightTilt", panels.right().tilt());
            tag.put("panels", data);
        }
        return tag;
    }

    void releasePlutoLease() {
        plutoParking=false;
        plutoParkingLease=null;
        plutoTransferLease=null;
    }

    boolean ownsPlutoTransfer(String lease) {
        return lease!=null && lease.equals(plutoTransferLease) && plutoBerth==null && mission.equals("rendezvous");
    }

    void configure(UUID target, double radius, double phase) {
        this.target = target;
        releasePlutoLease();
        plutoBerth = null;
        resume();
        attitude = "level";
        tracking = null;
        avoid = true;
        inclination = node = 0;
        eccentricity = StationKeeping.DEFAULT_ECCENTRICITY;
        this.radius = radius;
        this.phase = phase;
        dirty();
    }

    // Only a deliberate propulsion cutoff survives a restart, never an armed maneuver.
    record Sample(long tick, Vector3d position, Vector3d velocity, double mass, double flux,
                  String mission, int jets, boolean hazard) {}
    final ArrayDeque<Sample> recorder = new ArrayDeque<>(120);
    UserSatellites owner;
    final PowerBus power = new PowerBus();
    private long heartbeat = Long.MIN_VALUE;
    private boolean online;
    private int hardware;

    void connected(long now) {
        heartbeat = now;
        online = true;
    }

    void disarm() {
        releasePlutoLease();
        plutoBerth = null;
        cutControl(mission.equals("freefall") ? "freefall" : "coast");
        attitude = "free";
        tracking = null;
        avoid = online = false;
    }

    private void cutControl(String mode) {
        mission = mode;
        destination = null;
        pursuit = null;
        burnSeconds = 0;
        order = new Guidance.Order(mode, 0, 0, 0, false);
    }

    boolean enterFreefall() {
        // The older generated Earth landing mission keeps its exclusive
        // controls. A stock-kit survey, in contrast, never interlocks the
        // emergency engine cutoff, even on an empty bus.
        if (onMission()) return false;
        boolean hadBerth = plutoBerth != null;
        releasePlutoLease();
        plutoBerth = null;
        if (hadBerth || !mission.equals("freefall")) {
            cutControl("freefall");
            dirty();
        }
        return true;
    }

    boolean spend(double joules) {
        if (!power.spend(joules)) return false;
        dirty();
        return true;
    }

    void dirty() {
        if (owner == null) setDirty();
        else owner.setDirty();
    }

    /** A permanently removed craft must not recover its old print from disk after restart. */
    public void discardCamera() {
        camera.discard();
        dirty();
    }

    /** Ensure the latest completed print participates in the final save. */
    public void flushCameraPrint() {
        if (camera.printable() != null) dirty();
    }

    public final SatelliteCamera camera = new SatelliteCamera();
    SolarTracking.Panels panels = SolarTracking.REST;
    final Proximity proximity = new Proximity();
    private final CruiseApproach cruiseApproach = new CruiseApproach();
    final Vector3d command = new Vector3d(), pointing = new Vector3d(), lastForce = new Vector3d();
    final Vector3d acceleration = new Vector3d();
    private SolarSystem.Contact pursuit;
    private Guidance program;
    private final Vector3d rotation = new Vector3d(), desired = new Vector3d(), up = new Vector3d();
    private final Quaterniond error = new Quaterniond(), scratchRotation = new Quaterniond();
    private static final Vector3d ZERO = new Vector3d();
    private Guidance.Order order = new Guidance.Order("orbit", 0, 0, 5, true);
    String mission = "orbit", attitude = "level";
    UUID destination, tracking;
    double inclination, node, eccentricity, speed, burnSeconds;

    boolean avoid = true;
    double solarFlux;
    long sampleTick;

    void resume() {
        mission = target == null && owner != null ? "coast" : "orbit";
        destination = null;
        pursuit = null;
        burnSeconds = 0;
        order = new Guidance.Order(mission, 0, 0, 5, true);
    }

    public void update(SolarSystem system, ServerSubLevelContainer container) {
        if (camera.newPrint()) dirty();
        var self = system.readings().get(craft);
        if (self == null) return;
        sampleTick = container.getLevel().getGameTime();
        if (!(container.getSubLevel(craft) instanceof ServerSubLevel body)) return;
        if (owner != null && online && (sampleTick < heartbeat || sampleTick - heartbeat > 5)) disarm();
        hardware = owner == null ? (int) FragmentPieces.mask(body, Celestial.SATELLITE) : 7;
        var earth = onMission() ? system.find(container, Celestial.EARTH) : null;
        if (earth != null) landing.update(this, body, earth, container.physicsSystem().getPipeline());
        var sun = system.sun(container);
        double flux = 0;
        int count = 0, lit = 0;
        double illumination = 0;
        if (sun != null) {
            var star = Celestial.center(sun, sun.logicalPose());
            var core = Celestial.center(body, body.logicalPose());
            flux = SolarTracking.irradiance(star.distanceSquared(core));
            for (int i = 1; i <= 2; i++) {
                if ((hardware & 1 << i) == 0) continue;
                count++;
                int x = i == 1 ? -1 : 1;
                var rotation = body.logicalPose().orientation();
                var wing = rotation.transform(scratch.set(x, SolarTracking.OFFSET, 0));
                wing.add(core);
                if (!system.sight.clear(wing, star, sun.getUniqueId())) continue;
                lit++;
                if (owner == null) {
                    illumination++;
                } else {
                    var localSun = rotation.transformInverse(star.sub(wing, new Vector3d()));
                    illumination += panels.wing(x).incidence(localSun);
                }
            }
        }
        solarFlux = count == 0 ? 0 : flux * illumination / count;
        double before = power.charge;
        power.sample(sampleTick, count, solarFlux, lit == 0, owner == null || online);
        if (power.charge != before) dirty();
        if (owner != null && !online) return;
        double hull = Math.max(1.5, self.radius());
        proximity.reset(self.center(), self.velocity(), hull);
        UUID ignored = mission.equals("impact") ? destination : null;
        for (var other : system.readings().values()) {
            UUID id = other.id();
            if (!id.equals(craft) && !id.equals(ignored) && (plutoBerth == null || !plutoBerth.primary(id))) {
                proximity.check(id, other.center(), other.velocity(), other.radius());
            }
        }
        double rockRadius = 2.5;
        if (system.dormantMayApproach(self.center(), self.velocity(), rockRadius + hull + Proximity.SAFETY_MARGIN,
                Proximity.HORIZON_SECONDS)) {
            for (var rock : system.dormant()) {
                if (!rock.id().equals(ignored)) proximity.check(rock.id(), rock.position(), rock.velocity(), rockRadius);
            }
        }
        if (landing == null || !landing.steering()) decide(system, container, self);
        if (!recorder.isEmpty() && sampleTick < recorder.getLast().tick()) recorder.clear();
        if (recorder.isEmpty() || sampleTick - recorder.getLast().tick() >= 20) {
            if (recorder.size() == 120) recorder.removeFirst();
            recorder.addLast(new Sample(sampleTick, self.center(), self.velocity(), self.mass(), solarFlux,
                    mode(), jets, proximity.threat != null));
        }
    }

    // Player commands use the last sensor sweep. A fast Lua loop cannot
    // rescan all the belts or increment the charge timer on each call.
    void decide(SolarSystem system, ServerSubLevelContainer container, SolarSystem.Contact self) {
        var other = system.readings().get(destination);
        if (destination != null && other == null) other = system.contact(container, destination);
        pursuit = other;
        if (tracking != null) {
            var subject = system.contact(container, tracking);
            if (subject != null) pointing.set(subject.center()).sub(self.center());
            else {
                tracking = null;
                attitude = "level";
            }
        }
        double range = other != null ? other.center().distance(self.center()) : command.distance(self.center());
        if (mission.equals("rendezvous") && other != null) range = Math.max(0, range - other.radius() - self.radius() - 2);
        if (program == null) program = new Guidance();
        boolean evade = avoid && !(mission.equals("impact") && destination != null && destination.equals(proximity.threat));
        order = program.update(mission, evade, attitude, proximity.clearance, proximity.eta,
                destination == null || other != null, range, speed, Math.min(16, StationKeeping.MAX_FORCE / self.mass()));
        mission = order.mode();
        cruiseApproach.sample(system, self, other, mission, command, speed);
        if (other == null) destination = null;
    }

    private void stabilize(ServerSubLevel body, PhysicsPipeline pipeline, double dt) {
        if (order.damping() == 0) return;
        var pose = body.logicalPose().orientation();
        desired.zero();
        if (attitude.equals("rate")) pose.transform(desired.set(pointing));
        else if (order.level()) {
            if (plutoBerth != null) {
                plutoBerth.rotation(body, error, scratchRotation);
            } else if ((attitude.equals("point") || attitude.equals("track")) && pointing.lengthSquared() > 1e-10) {
                scratch.set(pointing).normalize();
                up.set(0, 1, 0);
                if (Math.abs(scratch.y) > 0.999) up.set(0, 0, 1);
                error.identity().lookAlong(scratch, up).conjugate().mul(scratchRotation.set(pose).conjugate());
            } else {
                pose.transform(up.set(0, 1, 0));
                if (onMission() && landing.steering()) {
                    var targetUp = landing.up(body);
                    error.rotationTo(up, targetUp);
                } else error.rotationTo(up.x, up.y, up.z, 0, 1, 0);
            }
            desired.set(error.x, error.y, error.z).mul(Math.copySign(4, error.w));
            if (desired.lengthSquared() > 1) desired.normalize();
        }
        desired.sub(pipeline.getAngularVelocity(body, rotation)).mul(Math.min(1, order.damping() * dt));
        if (desired.lengthSquared() > 4 * dt * dt) desired.normalize(2 * dt);
        if (desired.isFinite() && desired.lengthSquared() > 1e-16) {
            desired.mul(power.supply(4 * desired.length()));
            pipeline.addLinearAndAngularVelocity(body, ZERO, desired);
        }
    }

    public void correct(ServerSubLevel body, Vector3d center, double mass, Vector3d impulse,
                 ServerSubLevel host, Celestial type, BeltData.Rock sleeping, PhysicsPipeline pipeline, double dt) {
        jets = 0;
        lastForce.zero();
        if (dt <= 0 || (hardware & 1) == 0 || owner != null && !online) return;
        double before = power.charge;
        stabilize(body, pipeline, dt);
        if (before != power.charge) dirty();
        position.set(center);
        OrbitalSpace.velocity(body, pipeline, velocity);
        gravity.set(impulse).div(mass * dt);
        acceleration.set(gravity);
        force.zero();
        if (plutoBerth != null) {
            plutoBerth.steer(this, body, pipeline, gravity, force, mass);
            burn(body, impulse, mass, dt);
            return;
        }
        if (landing != null && landing.steering() && host != null) {
            landing.steer(this, body, host, pipeline, position, velocity, gravity, force, mass);
            burn(body, impulse, mass, dt);
            return;
        }
        switch (order.mode()) {
            case "orbit" -> orbit(host, type, sleeping, pipeline, mass, dt);
            case "burn", "localBurn" -> {
                force.set(command);
                if (order.mode().equals("localBurn")) body.logicalPose().transformNormal(force);
                force.mul(Math.clamp(burnSeconds / dt, 0, 1));
                burnSeconds -= dt;
                if (burnSeconds <= 0) resume();
            }
            case "coast", "freefall" -> { }
            default -> {
                var other = pursuit;
                if (other != null) {
                    scratch.set(other.center()).sub(center);
                    velocity.sub(other.velocity());
                } else if (order.mode().equals("velocity")) scratch.set(command);
                else scratch.set(command).sub(center);
                if (!order.mode().equals("velocity") && scratch.lengthSquared() > 1e-12) scratch.normalize(order.speed());
                cruiseApproach.limit(scratch, other == null ? null : other.velocity());
                force.set(scratch).sub(velocity).mul(2).sub(gravity).mul(mass);
            }
        }
        if (order.steer() > 0) {
            scratch.set(proximity.escape).mul(Math.min(mass * 16, StationKeeping.MAX_FORCE));
            force.lerp(scratch, order.steer());
        }
        burn(body, impulse, mass, dt);
    }

    private void burn(ServerSubLevel body, Vector3d impulse, double mass, double dt) {
        if (!force.isFinite()) return;
        StationKeeping.limit(force, mass);
        force.mul(power.supplyThrust(force.length() * dt));
        if (force.lengthSquared() > 0) dirty();
        lastForce.set(force);
        impulse.fma(dt, force);
        body.logicalPose().transformNormalInverse(force);
        for (Direction face : NOZZLES) {
            double component = force.x * face.getStepX() + force.y * face.getStepY() + force.z * face.getStepZ();
            if (component < -1e-6) jets |= 1 << face.ordinal();
        }
    }

    private void orbit(ServerSubLevel host, Celestial type, BeltData.Rock sleeping, PhysicsPipeline pipeline,
                       double mass, double dt) {
        if (type == null) return;
        double hostMass;
        if (sleeping != null) {
            position.sub(sleeping.position());
            velocity.sub(sleeping.velocity());
            hostMass = 0.005 * Long.bitCount(sleeping.pieces());
        } else {
            if (host == null || host.isRemoved() || host.getMassTracker().isInvalid()) return;
            hostMass = host.getMassTracker().getMass();
            host.logicalPose().transformPosition(scratch.set(host.getMassTracker().getCenterOfMass()));
            position.sub(OrbitalSpace.global(host, scratch));
            velocity.sub(OrbitalSpace.velocity(host, pipeline, scratch));
        }
        if (!(hostMass > 0 && Double.isFinite(hostMass)) || !position.isFinite() || !velocity.isFinite()) return;
        double mean = StationKeeping.rate(type, hostMass, mass, radius);
        double r = StationKeeping.orbitRadius(radius, eccentricity, phase);
        double rate = StationKeeping.angularRate(mean, radius, eccentricity, r);
        double radial = r * eccentricity * Math.sin(phase) * rate / (1 + eccentricity * Math.cos(phase));
        position.rotateY(node).rotateX(inclination);
        velocity.rotateY(node).rotateX(inclination);
        gravity.rotateY(node).rotateX(inclination);
        // At periapsis the reference radius accelerates outwards. Cancelling
        // this term would make station keeping continuously circularize the orbit.
        double radialAcceleration = r * rate * rate - mean * mean * radius * radius * radius / (r * r);
        StationKeeping.thrust(position, velocity, gravity, mass, r, phase, rate, radial, radialAcceleration, force);
        force.rotateX(-inclination).rotateY(-node);
        double midRadius = StationKeeping.orbitRadius(radius, eccentricity, phase + rate * dt * .5);
        phase = (phase + StationKeeping.angularRate(mean, radius, eccentricity, midRadius) * dt) % Math.TAU;
        dirty();
    }

    public int jets() {
        return jets;
    }
}
