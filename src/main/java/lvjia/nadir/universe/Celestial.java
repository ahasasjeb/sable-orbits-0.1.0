package lvjia.nadir.universe;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public enum Celestial {
    SUN(40),
    // JPL J2000 elements (a, e, i, L, longitude of perihelion, ascending node).
    // The smaller dwarf planets use approximate elements and chosen starting phases.
    MERCURY(5, 0.38710, 0.20564, 7.005, 252.25, 77.46, 48.33),
    VENUS(13, 0.72334, 0.00678, 3.395, 181.98, 131.60, 76.68),
    EARTH(13, 1, 0.01671, 0, 100.46, 102.94, 0),
    MARS(8, 1.52371, 0.09339, 1.850, -4.55, -23.94, 49.56),
    CERES(3, 2.77, 0.079, 10.59, 132, 152.98, 80.39),
    JUPITER(30, 5.20289, 0.04839, 1.304, 34.40, 14.73, 100.47),
    SATURN(25, 9.53668, 0.05386, 2.486, 49.95, 92.60, 113.66),
    URANUS(18, 19.18916, 0.04726, 0.773, 313.24, 170.95, 74.02),
    NEPTUNE(18, 30.06992, 0.00859, 1.770, -55.12, 44.96, 131.78),
    PLUTO(5, 39.48212, 0.24883, 17.14, 238.93, 224.07, 110.30),
    ASTEROID(0),
    ICE(0),
    HAUMEA(5, 43.12, 0.20, 28.21, 66, 2, 122),
    MAKEMAKE(5, 45.37, 0.16, 28.99, 230, 15, 79),
    ERIS(5, 67.94, 0.43, 43.97, 135, 187, 36),
    // Local moon systems have a separate playable length scale. Use phase/eccentricity seeds,
    // reserving a low lunar orbit around Earth's Moon and the measured Phobos/Deimos distance ratio.
    MOON(4, EARTH, 14, 15, 5.15, 0.0549, 12, 0),
    PHOBOS(2, MARS, 8.5, 35, 1, 0.0151),
    DEIMOS(2, MARS, 12, 206, 1, 0.0003, 2, PHOBOS.orbit.axis() * (23457.0 / 9375.0)),
    IO(4, JUPITER, 28, 0, 3, 0.0041),
    EUROPA(4, JUPITER, IO, 2, 60, 0.0094),
    GANYMEDE(6, JUPITER, IO, 4, 180, 0.0013),
    CALLISTO(5, JUPITER, 92, 288, 3, 0.0074),
    ENCELADUS(3, SATURN, 47, 80, 27, 0.0047),
    TITAN(6, SATURN, 78, 205, 27, 0.0288),
    TITANIA(4, URANUS, 29, 30, 98, 0.0011),
    OBERON(4, URANUS, 46, 220, 98, 0.0014),
    TRITON(5, NEPTUNE, 36, 305, 157, 0.00002),
    CHARON(3, PLUTO, 12, 100, 119, 0.0002),
    KUIPER(0),
    TROJAN(0),
    // Named, mineable block models.
    BENNU(0, 1.12639, 0.20375, 6.03, 62, 68, 2.06),
    EROS(0, 1.458, 0.223, 10.83, 204, 123, 304),
    DIDYMOS(0, 1.64251, 0.38329, 3.414, 27, 31.6, 73.2),
    DIMORPHOS(0, DIDYMOS, 8, 30, 170, 0.025),
    VESTA(0, 2.362, 0.0889, 7.14, 276, 254, 103.8),
    ARROKOTH(0, 44.58, 0.044, 2.45, 281, 340, 159),
    WATER(-1),
    SATELLITE(0);

    public static final int ATLAS_ROWS = KUIPER.ordinal();
    private static final Map<String, Celestial> BY_ID = new HashMap<>();
    static {
        for (Celestial type : values()) BY_ID.put(type.id(), type);
    }

    public static Celestial byId(String id) {
        Celestial type = BY_ID.get(id);
        if (type == null) throw new IllegalArgumentException("Unknown celestial body: " + id);
        return type;
    }

    /** Geometry for generation (positive), block model (0), or the variable-size water world (-1). */
    public final int side;
    final int legacySide;
    final double legacyAxis;
    private final double surfaceMass, legacySurfaceMass;
    private final String id = name().toLowerCase(Locale.ROOT);
    public final Celestial primary;
    final OrbitMath.Elements orbit;

    Celestial(int side) {
        this(side, null, null, 0);
    }

    Celestial(int side, double au, double e, double inclination, double longitude, double perihelion, double node) {
        this(side, null, OrbitMath.Elements.solar(au, e, inclination, longitude, perihelion, node),
                au * SystemScale.LEGACY.au());
    }

    Celestial(int side, Celestial primary, double radius, double phase, double tilt, double e) {
        this(side, primary, radius, phase, tilt, e, 2, 0);
    }

    Celestial(int side, Celestial primary, double radius, double phase, double tilt, double e,
              double clearance, double minimumAxis) {
        this(side, primary, moonElements(side, primary, radius, phase, tilt, e, clearance, minimumAxis),
                primary.side > 0 ? SystemScale.LEGACY.length(radius) : radius);
    }

    private static OrbitMath.Elements moonElements(int side, Celestial primary, double radius, double phase,
                                                    double tilt, double e, double clearance, double minimumAxis) {
        double axis = radius; // the two mineable asteroid models keep their actual block-scale binary
        if (primary.side > 0) {
            double contact = (primary.side + SystemScale.EXPANDED.roundedSide(side)) * Math.sqrt(3) / 2;
            axis = Math.max(SystemScale.EXPANDED.length(radius), (contact + clearance) / (1 - e));
        }
        return new OrbitMath.Elements(Math.max(axis, minimumAxis), e, Math.toRadians(tilt),
                Math.toRadians(phase), 0, 0);
    }

    Celestial(int side, Celestial primary, Celestial inner, double ratio, double phase, double e) {
        this(side, primary, inner.orbit.resonant(ratio, phase, e), OrbitMath.Elements.resonantAxis(inner.legacyAxis, ratio));
    }

    Celestial(int referenceSide, Celestial primary, OrbitMath.Elements orbit, double legacyAxis) {
        side = SystemScale.EXPANDED.roundedSide(referenceSide);
        legacySide = SystemScale.LEGACY.roundedSide(referenceSide);
        this.legacyAxis = legacyAxis;
        this.primary = primary;
        this.orbit = orbit;
        // Keep density and mass ratios, despite whole-block rounding and the shell/solid threshold.
        surfaceMass = surfaceMass(SystemScale.EXPANDED, referenceSide, side);
        legacySurfaceMass = surfaceMass(SystemScale.LEGACY, referenceSide, legacySide);
    }

    private static double surfaceMass(SystemScale scale, int referenceSide, int actualSide) {
        return actualSide > 0 ? scale.massScale() * blockCount(referenceSide) / blockCount(actualSide) : 1;
    }

    public double surfaceMassScale(SystemScale scale) {
        return scale == SystemScale.LEGACY ? legacySurfaceMass : surfaceMass;
    }

    private static int blockCount(int edge) {
        int inside = edge >= 18 ? edge - 2 : 0;
        return edge * edge * edge - inside * inside * inside;
    }

    public boolean belt() {
        return this == ASTEROID || this == KUIPER;
    }

    // JPL sidereal periods in days. One real orbital hour takes one simulation second.
    // Prograde motion in the XZ plane is about -Y.
    double spinRate() {
        double days = switch (this) {
            case SUN -> 25.38;
            case MERCURY -> 58.6462;
            case VENUS -> -243.018;
            case EARTH -> 0.99726968;
            case MARS -> 1.02595676;
            case JUPITER -> 0.41354;
            case SATURN -> 0.44401;
            case URANUS -> -0.71833;
            case NEPTUNE -> 0.67125;
            case CERES -> 0.37809042;
            case PLUTO -> -6.3872;
            case HAUMEA -> 0.1631;
            case MAKEMAKE -> 0.937;
            case ERIS -> 1.079;
            case DIDYMOS -> 2.26 / 24;
            case BENNU -> -4.296 / 24;
            case ARROKOTH -> 15.92 / 24;
            case EROS -> 5.27 / 24;
            case VESTA -> 5.342 / 24;
            case TROJAN -> 0.5;
            default -> 0; // Satellites and ring ice get synchronous spin in orbit().
        };
        return days == 0 ? 0 : -Math.TAU / (24 * days);
    }

    public boolean fragment() {
        return belt() || this == ICE || this == TROJAN;
    }

    public boolean namedAsteroid() {
        return side == 0 && this != SATELLITE && !fragment();
    }

    // Keep satellite orbits bound and Mercury/Venus L1 and L2 outside the enlarged cubes.
    // Any nearby player structure experiences the same extra acceleration.
    // Extra clearance for playable moons must not silently double their orbital clocks. Stretch
    // the existing local field in length and effective GM; leave interplanetary gravity untouched.
    private static final double EARTH_STRETCH = relativeStretch(MOON);
    private static final double MARS_STRETCH = relativeStretch(PHOBOS);
    private static final double JUPITER_STRETCH = relativeStretch(IO);

    private static double relativeStretch(Celestial satellite) {
        return satellite.orbit.axis() / (satellite.legacyAxis * (SystemScale.EXPANDED.au() / SystemScale.LEGACY.au()));
    }

    public double localGravity(double distanceSquared, SystemScale scale) {
        double range = switch (this) {
            case DIDYMOS -> 10;
            case MERCURY -> 7;
            case VENUS -> 15;
            case EARTH, MARS -> 20;
            case JUPITER -> 110;
            default -> 0;
        };
        double stretch = scale == SystemScale.LEGACY ? 1 : switch (this) {
            case EARTH -> EARTH_STRETCH;
            case MARS -> MARS_STRETCH;
            case JUPITER -> JUPITER_STRETCH;
            default -> 1;
        };
        if (side > 0) range = scale.length(range) * stretch;
        if (range == 0 || distanceSquared >= 4 * range * range) return 0;
        double falloff = Math.min(1, 2 - Math.sqrt(distanceSquared) / range);
        // Keep Earth and Mars light enough to avoid destabilising the inner planets.
        double nearMultiplier = switch (this) {
            case DIDYMOS -> 400;
            case MERCURY -> 80;
            case VENUS -> 4;
            case JUPITER -> 3;
            default -> 62.5;
        };
        return OrbitMath.pairGravity(this, null) * (nearMultiplier * stretch * stretch * stretch - 1) * falloff;
    }

    public String id() {
        return id;
    }

    // Construction can move the mass center away from the original geometry.
    public static Vector3d center(SubLevel body, Pose3dc pose, int side) {
        BlockPos anchor = body.getPlot().getCenterBlock();
        double offset = (side % 2) * 0.5;
        return pose.transformPosition(new Vector3d(anchor.getX() + offset, anchor.getY() + offset,
                anchor.getZ() + offset));
    }
}
