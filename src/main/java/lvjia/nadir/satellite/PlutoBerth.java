package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.imaging.SatelliteCamera;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.world.PlanetTravel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.Locale;
import java.util.Map;

/**
 * Fixed survey berths over Pluto's six Minecraft faces, for a stock Workshop kit.
 * This device does not see pixels, search terrain, read marker types, or accept
 * world-space flight targets. A soft docking cycle is possible only straight
 * down from a stationary berth over an exposed, sturdy, unobstructed surface.
 * Position and velocity are measured; only Satellite.burn applies a linear impulse.
 */
final class PlutoBerth {
    enum Stage { SURVEY, SURVEY_DONE, RISE, TURN, APPROACH, HOVER, DESCENT, CONTACT, ASCENT, PARK }
    static final int LIMIT = Celestial.PLUTO.width() / 2 - 2;
    static final double STANDOFF = 24, MAX_ENTRY_SPEED = 5;
    static final int DWELL = 100;
    private final ServerSubLevel planet, moon;
    private final int half;
    private Direction face = Direction.UP, uAxis = Direction.EAST, vAxis = Direction.SOUTH;
    private int u, v;
    private Stage stage = Stage.RISE;
    private String reason = "";
    private BlockPos pad;
    private long stable = -1, entered, lastGuard = Long.MIN_VALUE;
    private boolean parkAfterLift;
    // Transient run identity, never persisted. Old CC coroutines cannot affect a replacement.
    final String lease=java.util.UUID.randomUUID().toString();
    private PlutoSurvey survey;
    private final Vector3d localR=new Vector3d(), localV=new Vector3d(), localView=new Vector3d();
    private final Vector3d cameraRay=new Vector3d(), transportedUp=new Vector3d();
    private long lastReview=Long.MIN_VALUE;
    private final TouchdownWindow touchdown = new TouchdownWindow();
    private double parkedRadius, gap = Double.NaN, normalSpeed, drift, offset;
    private final Vector3d normal = new Vector3d(), chartUp = new Vector3d(), berth = new Vector3d();
    private final Vector3d ground = new Vector3d(), to = new Vector3d(), desired = new Vector3d();
    private final Vector3d r = new Vector3d(), rv = new Vector3d(), center = new Vector3d(), goal = new Vector3d();
    private final Vector3d moonR = new Vector3d(), moonV = new Vector3d(), spin = new Vector3d(), tmp = new Vector3d();
    private final Vector3d physical = new Vector3d(), foot = new Vector3d();
    private double moonClear, surfaceSpeed;
    private final java.util.ArrayList<net.minecraft.world.phys.AABB> hullBoxes = new java.util.ArrayList<>(4);
    private final Vector3d below = new Vector3d();

    PlutoBerth(ServerSubLevel planet, ServerSubLevel moon, int half) {
        this.planet = planet;
        this.moon = moon;
        this.half = half;
    }

    boolean primary(java.util.UUID id) {
        return id.equals(planet.getUniqueId()) || id.equals(moon.getUniqueId());
    }

    private void set(Stage next, long now) {
        stage = next;
        entered = now;
        stable = -1;
    }

    private boolean settled(boolean ok, long now, int ticks) {
        if (!ok) stable = -1;
        else if (stable < 0) stable = now;
        return stable >= 0 && now - stable >= ticks;
    }

    static boolean stock(ServerSubLevel ship) {
        var b = ship.getPlot().getBoundingBox();
        var a = ship.getPlot().getCenterBlock();
        // A kit is made of three parts. The onboard CraftOS computer is a
        // real fourth collider, conventionally on the back (+Z) of the core.
        var level=ship.getLevel();
        if (b.minX()!=a.getX()-1 || b.maxX()!=a.getX()+1 || b.minY()<a.getY()-1 || b.maxY()>a.getY()+1
                || b.minZ()!=a.getZ() || b.maxZ()>a.getZ()+1
                || !level.getBlockState(a).is(Workshop.CORE.get()) || !level.getBlockState(a.east()).is(Workshop.WING.get())
                || !level.getBlockState(a.west()).is(Workshop.WING.get())) return false;
        int computers=0;
        for (var p:BlockPos.betweenClosed(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())) {
            if (p.equals(a) || p.equals(a.east()) || p.equals(a.west()) || level.isEmptyBlock(p)) continue;
            var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock());
            if (!id.getNamespace().equals("computercraft") || !(id.getPath().equals("computer_normal")
                    || id.getPath().equals("computer_advanced"))) return false;
            computers++;
        }
        return computers==1;
    }

    String startSurvey(ServerSubLevel ship, PhysicsPipeline pipeline) {
        if (survey!=null || !measure(ship,pipeline) || r.length()>135 || rv.length()>MAX_ENTRY_SPEED || r.length()<1)
            return "slow Pluto rendezvous required";
        planet.logicalPose().orientation().transformInverse(localR.set(r));
        survey=new PlutoSurvey(localR);
        set(Stage.SURVEY,ship.getLevel().getGameTime());
        return null;
    }

    private boolean scanning() { return stage==Stage.SURVEY || stage==Stage.SURVEY_DONE; }

    String select(ServerSubLevel ship, PhysicsPipeline pipeline, Direction side, int x, int y) {
        if (Math.abs((long)x) > LIMIT || Math.abs((long)y) > LIMIT) return "outside survey chart";
        if (stage == Stage.DESCENT || stage == Stage.CONTACT || stage == Stage.ASCENT) return "docking cycle busy";
        if (!measure(ship, pipeline)) return "Pluto or Charon unavailable";
        if (r.length() > 135 || rv.length() > MAX_ENTRY_SPEED) return "slow rendezvous required";
        boolean adjacent = stage == Stage.HOVER && reason.isEmpty() && face == side && surfaceSpeed < .5;
        if (stage==Stage.SURVEY) return "finish orbital survey first";
        face = side; u = x; v = y; pad = null; reason = "";
        uAxis = face.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        vAxis = face.getAxis() == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
        chart();
        // Direct manoeuvre only at low speed, on the already visible side,
        // with a safe straight segment. All other arrivals first use the exterior shell.
        var current = r.lengthSquared() > .01 ? r.normalize(new Vector3d()) : new Vector3d();
        boolean direct = rv.length() < 1 && current.dot(normal) > .93
                && segmentDistance(r, berth, new Vector3d()) > half + 3;
        set(adjacent || direct ? Stage.APPROACH : Stage.RISE, ship.getLevel().getGameTime());
        return null;
    }

    private void chart() {
        normal.set(face.getStepX(), face.getStepY(), face.getStepZ());
        chartUp.set(vAxis.getStepX(), vAxis.getStepY(), vAxis.getStepZ());
        var pose = planet.logicalPose();
        pose.orientation().transform(normal);
        pose.orientation().transform(chartUp);
        var a = planet.getPlot().getCenterBlock().relative(uAxis, u).relative(vAxis, v);
        localPoint(a, ground);
        berth.set(ground).fma(half+.5+STANDOFF, normal);
        ground.fma(half+.5, normal); // nominal chart plane, never a marker or block query
    }

    private void localPoint(BlockPos a, Vector3d dest) {
        var q = planet.logicalPose();
        dest.set(a.getX()+.5, a.getY()+.5, a.getZ()+.5).sub(planet.getMassTracker().getCenterOfMass());
        q.orientation().transform(dest);
    }

    private boolean measure(ServerSubLevel ship, PhysicsPipeline pipeline) {
        if (planet.isRemoved() || moon.isRemoved() || planet.getMassTracker().isInvalid() || moon.getMassTracker().isInvalid()) return false;
        center.set(Nadir.center(planet));
        r.set(Nadir.center(ship)).sub(center);
        var hostVelocity = OrbitalSpace.velocity(planet, pipeline, tmp);
        OrbitalSpace.velocity(ship, pipeline, rv).sub(hostVelocity);
        OrbitalSpace.velocity(moon, pipeline, moonV).sub(hostVelocity);
        pipeline.getAngularVelocity(planet, spin);
        moonR.set(Nadir.center(moon)).sub(center);
        var box = moon.getPlot().getBoundingBox();
        double sx = box.maxX()-box.minX()+1., sy = box.maxY()-box.minY()+1., sz = box.maxZ()-box.minZ()+1.;
        moonClear = .5*Math.sqrt(sx*sx+sy*sy+sz*sz) + 1.8 + 3;
        parkedRadius = Math.max(70, moonR.length()*1.35 + moonClear + 12);
        chart();
        if (scanning()) {
            // The actual camera lens is offset from this stock kit's COM.
            cameraRay.set(Celestial.center(planet,planet.logicalPose())).sub(SatelliteCamera.eye(ship)).normalize();
            normal.set(cameraRay).negate();
            planet.logicalPose().orientation().transformInverse(localView.set(normal));
            if (transportedUp.lengthSquared()<.5) ship.logicalPose().orientation().transform(transportedUp.set(0,1,0));
            transportedUp.fma(-transportedUp.dot(normal),normal);
            if (transportedUp.lengthSquared()<1e-8)
                transportedUp.set(Math.abs(normal.y)<.8?0:1,Math.abs(normal.y)<.8?1:0,0).orthogonalize(normal);
            chartUp.set(transportedUp.normalize());
        }
        to.set(spin).cross(r);
        desired.set(rv).sub(to);
        surfaceSpeed = desired.length();
        normalSpeed = desired.dot(normal);
        drift = desired.fma(-normalSpeed, normal).length();
        to.set(r).sub(berth);
        offset = to.fma(-to.dot(normal), normal).length();
        return r.isFinite() && rv.isFinite() && moonR.isFinite() && moonV.isFinite();
    }

    // Shape reads are limited to the freshly checked stock kit, once per
    // guard refresh. No level/chunk query per shape corner per physics substep.
    private void sampleHull(ServerSubLevel ship) {
        hullBoxes.clear();
        var b = ship.getPlot().getBoundingBox();
        var level = ship.getLevel();
        var com = ship.getMassTracker().getCenterOfMass();
        for (var cell:BlockPos.betweenClosed(b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ())) {
            var block = level.getBlockState(cell);
            if (!block.isAir()) for (var box:block.getCollisionShape(level,cell).toAabbs()) {
                hullBoxes.add(box.move(cell.getX()-com.x(),cell.getY()-com.y(),cell.getZ()-com.z()));
            }
        }
    }

    // Signed gap between actual transmitting kit (including computer and
    // wings) and support plane; a commanded altitude is not touchdown.
    private void contactGap(ServerSubLevel ship) {
        var p = ship.logicalPose();
        p.orientation().transformInverse(below.set(normal));
        double min = Double.POSITIVE_INFINITY;
        for (var box:hullBoxes) {
            double x = below.x<0?box.maxX:box.minX, y = below.y<0?box.maxY:box.minY, z = below.z<0?box.maxZ:box.minZ;
            double dot=below.dot(x,y,z);
            if (dot<min) { min=dot; foot.set(x,y,z); }
        }
        p.orientation().transform(foot);
        localPoint(pad, physical);
        physical.fma(.5, normal);
        gap = to.set(r).add(foot).sub(physical).dot(normal);
    }

    private BlockPos column() {
        var center = planet.getPlot().getCenterBlock().relative(uAxis, u).relative(vAxis, v);
        return PlanetTravel.top(planet.getLevel(), center.relative(face, half + 9), face, 12);
    }

    private boolean clear(BlockPos support) {
        if (support == null) return false;
        var level = planet.getLevel();
        var state = level.getBlockState(support);
        if (!state.getFluidState().isEmpty() || !state.isCollisionShapeFullBlock(level, support)
                || !state.isFaceSturdy(level, support, face)) return false;
        // Low corners beside the arms are legal. Nothing may project above
        // the pad within this conservative 5x5 swept stock-kit footprint.
        for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++) {
            var at = support.relative(uAxis,i).relative(vAxis,j).mutable();
            for (int h=1;h<=STANDOFF+4;h++) {
                at.move(face);
                var s = level.getBlockState(at);
                if (!s.isAir() && (!s.getFluidState().isEmpty() || !s.getCollisionShape(level,at).isEmpty())) return false;
            }
        }
        return true;
    }

    String dock(ServerSubLevel ship, PhysicsPipeline pipeline) {
        if (!measure(ship, pipeline) || stage != Stage.HOVER || surfaceSpeed > .25 || offset > .42)
            return "stationary survey berth required";
        BlockPos found = column();
        if (!clear(found)) return "landing column is obstructed or unsupported";
        localPoint(found, physical);
        if (segmentDistance(berth, physical, moonR) < moonClear + 3) return "Charon blocks the landing column";
        sampleHull(ship);
        if (hullBoxes.isEmpty()) return "satellite collision shape unavailable";
        pad = found; reason = ""; parkAfterLift = false; lastGuard = Long.MIN_VALUE;
        touchdown.reset();
        set(Stage.DESCENT, ship.getLevel().getGameTime());
        return null;
    }

    void park(long now, String why) {
        reason = why;
        if (stage == Stage.DESCENT || stage == Stage.CONTACT || stage == Stage.ASCENT) {
            parkAfterLift = true;
            if (stage != Stage.ASCENT) set(Stage.ASCENT, now);
        } else set(Stage.PARK, now);
    }

    private static double segmentDistance(Vector3d a, Vector3d b, Vector3d p) {
        var ab = b.sub(a, new Vector3d());
        var ap = p.sub(a, new Vector3d());
        double t = Math.clamp(ab.dot(ap)/Math.max(1e-10,ab.lengthSquared()), 0, 1);
        return ap.fma(-t, ab).length();
    }

    private boolean blocked(Vector3d a, Vector3d b) {
        // Relative future endpoint, with padding for the moon's motion.
        return segmentDistance(a,b,moonR) < moonClear + 2 + Math.min(2., moonV.length()*3);
    }

    private boolean aligned(ServerSubLevel ship) {
        return ship.logicalPose().orientation().transform(to.set(0,0,-1)).dot(normal) < -.9998;
    }

    /** Called from the ordinary torque controller, not an orientation write. */
    void rotation(ServerSubLevel ship, Quaterniond result, Quaterniond inverse) {
        result.identity().lookAlong(-normal.x,-normal.y,-normal.z,chartUp.x,chartUp.y,chartUp.z)
                .conjugate().mul(inverse.set(ship.logicalPose().orientation()).conjugate());
    }

    private double alignment(ServerSubLevel ship) {
        return ship.logicalPose().orientation().transform(to.set(0,0,-1)).dot(cameraRay);
    }

    boolean ready(ServerSubLevel ship, PhysicsPipeline pipe, boolean moving) {
        if (!measure(ship,pipe)) return false;
        long now=ship.getLevel().getGameTime();
        if (moving) return stage==Stage.SURVEY && survey.due(now,localView,alignment(ship));
        return stage==Stage.HOVER && reason.isEmpty() && offset<=.45 && surfaceSpeed<=.3 && aligned(ship)
                && (lastReview==Long.MIN_VALUE || now-lastReview>=40);
    }

    Map<String,Object> exposure(ServerSubLevel ship, PhysicsPipeline pipe, boolean moving, int id, double fov) {
        // Called immediately after accepting a shutter on the same server-thread tick.
        long now=ship.getLevel().getGameTime();
        Map<String,Object> result=new java.util.HashMap<>(status(ship,pipe));
        if (moving) survey.exposed(now,localView); else lastReview=now;
        result.put("stage","sample"); result.put("id",id); result.put("tick",now);
        result.put("reticles",PlutoSurveyChart.reticles(planet,ship,half,fov,moving?null:face,u,v));
        return result;
    }

    Map<String,Object> status(ServerSubLevel ship, PhysicsPipeline pipeline) {
        if (!measure(ship,pipeline)) return Map.of("stage","unavailable");
        if (scanning()) {
            long now=ship.getLevel().getGameTime();
            return Map.ofEntries(Map.entry("stage",stage.name().toLowerCase(Locale.ROOT)), Map.entry("reason",reason),
                    Map.entry("tick",now),Map.entry("pass",survey.pass()),Map.entry("arc",survey.degrees()),
                    Map.entry("surveyRadius",parkedRadius),Map.entry("frames",survey.frames()),Map.entry("lease",lease),
                    Map.entry("alignment",alignment(ship)),Map.entry("sampleDue",survey.due(now,localView,alignment(ship))),
                    Map.entry("moonGap",r.distance(moonR)-moonClear+3));
        }
        // Normalized reticle of the current fixed chart cell only. The camera
        // and chart are independent of the existence/identity of a marker.
        var fixed = new Vector3d(center).add(ground).sub(SatelliteCamera.eye(ship));
        ship.logicalPose().orientation().transformInverse(fixed);
        return Map.ofEntries(Map.entry("stage",stage.name().toLowerCase(Locale.ROOT)), Map.entry("reason",reason),
                Map.entry("face",face.getName()),Map.entry("u",u),Map.entry("v",v),
                Map.entry("tick",ship.getLevel().getGameTime()),Map.entry("reticleX",fixed.x),
                Map.entry("reticleY",fixed.y),Map.entry("depth",-fixed.z),Map.entry("offset",offset),
                Map.entry("surfaceSpeed",surfaceSpeed),Map.entry("normalSpeed",normalSpeed),Map.entry("drift",drift),Map.entry("moonGap",r.distance(moonR)-moonClear+3),
                Map.entry("contactGap",Double.isFinite(gap)?gap:1e6));
    }

    private void curve(Vector3d direction) {
        double n = r.length();
        var axis = r.cross(direction, tmp);
        double theta = Math.atan2(axis.length(),r.dot(direction));
        if (axis.lengthSquared()<1e-10) {
            axis.set(Math.abs(r.y)<.8*n?0:1,Math.abs(r.y)<.8*n?1:0,0).orthogonalize(r);
        }
        axis.normalize();
        goal.set(r).normalize(parkedRadius).rotateAxis(Math.min(Math.toRadians(18),theta),axis.x,axis.y,axis.z);
    }

    private void orbit(Satellite flight) {
        double i = Math.atan2(r.y,r.z);
        double phase = Math.atan2(Math.hypot(r.y,r.z),r.x);
        flight.configure(planet.getUniqueId(),parkedRadius,phase);
        flight.inclination=i; flight.eccentricity=.001;
        flight.plutoParking=true; flight.plutoParkingLease=lease;
        flight.dirty(); // configure clears this transient controller and restores level + normal avoidance
    }

    /** An atomic, one-way clearance check on an existing mission parking orbit.
     * It neither issues a flight order nor changes mode, phase or orbital plane.
     * A freefall/pilot reconfiguration between CC reads cannot be undone here. */
    static String widenIfCurrent(Satellite flight, java.util.UUID pluto, double minPeriapsis) {
        if (!flight.plutoParking || !flight.mission.equals("orbit") || !pluto.equals(flight.target))
            return "released";
        if (!Double.isFinite(minPeriapsis) || minPeriapsis<=0) return "unavailable";
        double factor=1-flight.eccentricity;
        if (flight.radius*factor>minPeriapsis) return "unchanged";
        double revised=(minPeriapsis+20)/factor;
        if (!Double.isFinite(revised) || revised>StationKeeping.MAX_RADIUS) return "unavailable";
        if (!flight.spend(12)) return "power_low";
        flight.radius=revised;
        flight.dirty();
        return "expanded";
    }

    void steer(Satellite flight, ServerSubLevel ship, PhysicsPipeline pipeline, Vector3d gravity, Vector3d force, double mass) {
        long now = ship.getLevel().getGameTime();
        if (!measure(ship,pipeline) || r.lengthSquared()<1e-8) {
            flight.disarm(); force.zero(); return;
        }
        if (stage != Stage.PARK && stage != Stage.ASCENT && flight.power.charge < 1800) park(now,"return reserve");
        if (stage != Stage.PARK && stage != Stage.HOVER && stage != Stage.CONTACT
                && now-entered>(scanning()?12000:3200)) park(now,"berth timeout");
        double cap = 4;
        boolean fixed = false;
        boolean tracking=false;
        switch(stage) {
            case SURVEY,SURVEY_DONE -> {
                var body=planet.logicalPose().orientation();
                body.transformInverse(localR.set(r));
                body.transformInverse(localV.set(rv).sub(to.set(spin).cross(r)));
                survey.velocity(localR,localV,parkedRadius,desired);
                body.transform(desired); desired.add(to.set(spin).cross(r));
                if (stage==Stage.SURVEY && survey.done()) set(Stage.SURVEY_DONE,now);
                tracking=true;
            }
            case RISE, PARK -> {
                goal.set(r).normalize(parkedRadius);
                if (Math.abs(r.length()-parkedRadius)<.9 && rv.length()<.9) {
                    if (stage == Stage.PARK) { orbit(flight); force.zero(); return; }
                    set(Stage.TURN,now);
                }
            }
            case TURN -> {
                curve(berth);
                if (r.angle(berth)<.012 && Math.abs(r.length()-parkedRadius)<1.5) {
                    if (blocked(r,berth)) { reason="Charon blocks this face"; set(Stage.HOVER,now); }
                    else set(Stage.APPROACH,now);
                }
            }
            case APPROACH,HOVER -> {
                if (!reason.isEmpty()) {
                    goal.set(r); // reject this berth without crossing the occluding moon
                } else if (blocked(r,berth)) {
                    reason="Charon blocks this berth"; set(Stage.HOVER,now); goal.set(r);
                } else {
                    goal.set(berth); fixed=true;
                    if (stage == Stage.APPROACH && settled(r.distanceSquared(berth)<.09
                            && aligned(ship) && surfaceSpeed<.22,now,8)) set(Stage.HOVER,now);
                }
            }
            case DESCENT,CONTACT -> {
                if ((lastGuard == Long.MIN_VALUE || now-lastGuard>=10)
                        && (!stock(ship) || !pad.equals(column()) || !clear(pad)) || blocked(r,ground) || offset>.85) {
                    park(now,"landing column changed or drifted"); goal.set(berth);
                } else {
                    if (lastGuard==Long.MIN_VALUE || now-lastGuard>=10) {
                        lastGuard=now;
                        sampleHull(ship);
                    }
                    contactGap(ship);
                    // The kit's contact face is its core; wings sit behind the
                    // nose. A tiny preload lets the actual collider carry it.
                    goal.set(physical).fma(-foot.dot(normal)-.10,normal); fixed=true;
                    cap = gap < 2 ? .20 : .72;
                    // Keep camera settling (before the exposure) distinct from
                    // supporting the landed hull. The latter is measured at
                    // independent ticks using a position fixed to the real pad.
                    planet.logicalPose().orientation().transformInverse(to.set(r).sub(physical));
                    boolean supported=touchdown.sample(now,gap,offset,to);
                    if (stage==Stage.DESCENT && supported) set(Stage.CONTACT,now);
                    if (stage==Stage.CONTACT) {
                        if (!supported) set(Stage.DESCENT,now);
                        else if (now-entered>=DWELL) { parkAfterLift=true; set(Stage.ASCENT,now); }
                    }
                }
            }
            case ASCENT -> {
                goal.set(berth); cap=gap<2? .75:2.4; fixed=true;
                if (pad!=null) contactGap(ship);
                if (r.distanceSquared(berth)<.36 && surfaceSpeed<.4) {
                    set(parkAfterLift?Stage.PARK:Stage.HOVER,now);
                }
            }
        }
        if (!tracking) {
            desired.set(goal).sub(r).mul(1.25);
            if (desired.lengthSquared()>cap*cap) desired.normalize(cap);
        }
        if (fixed) desired.add(to.set(spin).cross(r));
        if (flight.proximity.threat != null) {
            // Pluto and Charon are handled above. Never disable normal debris,
            // ship or other-body avoidance just because the berth is active.
            if (stage != Stage.PARK && stage != Stage.ASCENT) park(now,"unrelated obstacle");
            desired.set(flight.proximity.escape).mul(3);
            if (r.length()<half+STANDOFF+4) desired.fma(-Math.min(0,desired.dot(normal)),normal);
        }
        avoidMoon(desired);
        force.set(desired).sub(rv).mul(3.5).sub(gravity).mul(mass);
    }

    /** Radial clearance pause/slide around Charon, including its measured motion. */
    private void avoidMoon(Vector3d desiredVelocity) {
        var away = to.set(r).sub(moonR); double d=away.length();
        if (d>moonClear+16 || d<1e-6) return;
        away.div(d);
        var v=tmp.set(desiredVelocity).sub(moonV);
        double inward=-v.dot(away);
        double maxIn=Math.max(0,(d-moonClear-1)*.5);
        if (inward>maxIn) desiredVelocity.fma(inward-maxIn,away);
        if (d<moonClear+1) desiredVelocity.fma(Math.min(3,moonClear+1-d),away);
        // A radial exit might face the moon. Bias sideways along its limb
        // rather than repeatedly trying a line straight through the sphere.
        if ((scanning() || stage==Stage.RISE || stage==Stage.PARK || stage==Stage.TURN) && inward>maxIn+.25) {
            var tangent=tmp.set(r).normalize();
            tangent.fma(-tangent.dot(away),away);
            if(tangent.lengthSquared()<.04) tangent.set(Math.abs(away.y)<.8?0:1, Math.abs(away.y)<.8?1:0,0).orthogonalize(away);
            desiredVelocity.add(tangent.normalize(2.3));
        }
    }
}
