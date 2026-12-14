package dev.sableorbits;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;

import java.util.Locale;

/** The first thirteen texture rows also serve worlds created before the scale change. */
enum Celestial {
    SUN(16),
    // JPL J2000 elements (a, e, i, L, longitude of perihelion, ascending node).
    // The smaller dwarf planets use approximate elements and chosen starting phases.
    MERCURY(2, 0.38710, 0.20564, 7.005, 252.25, 77.46, 48.33),
    VENUS(5, 0.72334, 0.00678, 3.395, 181.98, 131.60, 76.68),
    EARTH(5, 1, 0.01671, 0, 100.46, 102.94, 0),
    MARS(3, 1.52371, 0.09339, 1.850, -4.55, -23.94, 49.56),
    CERES(1, 2.77, 0.079, 10.59, 132, 152.98, 80.39),
    JUPITER(12, 5.20289, 0.04839, 1.304, 34.40, 14.73, 100.47),
    SATURN(10, 9.53668, 0.05386, 2.486, 49.95, 92.60, 113.66),
    URANUS(7, 19.18916, 0.04726, 0.773, 313.24, 170.95, 74.02),
    NEPTUNE(7, 30.06992, 0.00859, 1.770, -55.12, 44.96, 131.78),
    PLUTO(2, 39.48212, 0.24883, 17.14, 238.93, 224.07, 110.30),
    ASTEROID(1),
    ICE(1),
    HAUMEA(2, 43.12, 0.20, 28.21, 66, 2, 122),
    MAKEMAKE(2, 45.37, 0.16, 28.99, 230, 15, 79),
    ERIS(2, 67.94, 0.43, 43.97, 135, 187, 36),
    // Satellites retain game-scale separations and their resonance phases.
    MOON(4, EARTH, 14, 15, 5.15, 0.0549),
    PHOBOS(2, MARS, 8.5, 35, 1, 0.0151),
    DEIMOS(2, MARS, 12, 206, 1, 0.0003),
    IO(4, JUPITER, 28, 0, 3, 0.0041),
    EUROPA(4, JUPITER, OrbitMath.resonantRadius(IO.orbit.axis(), 2), 60, 3, 0.0094),
    GANYMEDE(6, JUPITER, OrbitMath.resonantRadius(IO.orbit.axis(), 4), 180, 3, 0.0013),
    CALLISTO(5, JUPITER, 92, 288, 3, 0.0074),
    ENCELADUS(3, SATURN, 47, 80, 27, 0.0047),
    TITAN(6, SATURN, 78, 205, 27, 0.0288),
    TITANIA(4, URANUS, 29, 30, 98, 0.0011),
    OBERON(4, URANUS, 46, 220, 98, 0.0014),
    TRITON(5, NEPTUNE, 36, 305, 157, 0.00002),
    CHARON(3, PLUTO, 12, 100, 119, 0.0002),
    KUIPER(1),
    TROJAN(1),
    // Named, mineable block models. Keep these after the existing network and atlas IDs.
    BENNU(0, 1.12639, 0.20375, 6.03, 62, 68, 2.06),
    EROS(0, 1.458, 0.223, 10.83, 204, 123, 304),
    DIDYMOS(0, 1.64251, 0.38329, 3.414, 27, 31.6, 73.2),
    DIMORPHOS(0, DIDYMOS, 8, 30, 170, 0.025),
    VESTA(0, 2.362, 0.0889, 7.14, 276, 254, 103.8),
    ARROKOTH(0, 44.58, 0.044, 2.45, 281, 340, 159);

    static final int ATLAS_ROWS = KUIPER.ordinal();
    static final double AU = 250;
    final int side;
    final int legacySide;
    final Celestial primary;
    final OrbitMath.Elements orbit;

    Celestial(int oldSize) {
        this(oldSize, (int) Math.round(oldSize * 2.5), null, null);
    }

    Celestial(int oldSize, double au, double e, double inclination, double longitude, double perihelion, double node) {
        this(oldSize, (int) Math.round(oldSize * 2.5), null,
                OrbitMath.Elements.solar(au, e, inclination, longitude, perihelion, node));
    }

    Celestial(int side, Celestial primary, double radius, double phase, double tilt, double e) {
        this(side, side, primary, new OrbitMath.Elements(radius, e, Math.toRadians(tilt), Math.toRadians(phase), 0, 0));
    }

    Celestial(int legacySide, int side, Celestial primary, OrbitMath.Elements orbit) {
        this.legacySide = legacySide;
        this.side = side;
        this.primary = primary;
        this.orbit = orbit;
    }

    boolean fragment() {
        return this == ASTEROID || this == ICE || this == KUIPER || this == TROJAN;
    }

    boolean namedAsteroid() {
        return side == 0;
    }

    // Keep satellite orbits bound and Mercury/Venus L1 and L2 outside the enlarged cubes.
    // Any nearby player structure experiences the same extra acceleration.
    double localGravity(double distanceSquared) {
        double range = switch (this) {
            case DIDYMOS -> 10;
            case MERCURY -> 7;
            case VENUS -> 15;
            case EARTH, MARS -> 20;
            case JUPITER -> 110;
            default -> 0;
        };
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
        return OrbitMath.SOLAR_G * (nearMultiplier - 1) * falloff;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    // Construction can move the mass center away from the original geometry.
    static Vector3d center(SubLevel body, Pose3dc pose, int side) {
        BlockPos anchor = body.getPlot().getCenterBlock();
        double offset = (side % 2) * 0.5;
        return pose.transformPosition(new Vector3d(anchor.getX() + offset, anchor.getY() + offset,
                anchor.getZ() + offset));
    }
}
