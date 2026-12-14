package dev.sableorbits;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;

import java.util.Locale;

/** The first thirteen texture rows also serve worlds created before the scale change. */
enum Celestial {
    SUN(16, 0, 0),
    MERCURY(2, 0.387, 30),
    VENUS(5, 0.723, 162),
    EARTH(5, 1, 270),
    MARS(3, 1.524, 45),
    CERES(1, 2.77, 132),
    JUPITER(12, 5.203, 308),
    SATURN(10, 9.54, 225),
    URANUS(7, 19.19, 78),
    NEPTUNE(7, 30.07, 320),
    PLUTO(2, 39.48, 178),
    ASTEROID(1, 0, 0),
    ICE(1, 0, 0),
    HAUMEA(2, 43.1, 66),
    MAKEMAKE(2, 45.8, 230),
    ERIS(2, 67.8, 135),
    MOON(4, EARTH, 14, 15, 5),
    PHOBOS(2, MARS, 8.5, 35, 1),
    DEIMOS(2, MARS, 12, 206, 1),
    IO(4, JUPITER, 28, 0, 3),
    EUROPA(4, JUPITER, OrbitMath.resonantRadius(IO.radius, 2), 60, 3),
    GANYMEDE(6, JUPITER, OrbitMath.resonantRadius(IO.radius, 4), 180, 3),
    CALLISTO(5, JUPITER, 92, 288, 3),
    ENCELADUS(3, SATURN, 47, 80, 27),
    TITAN(6, SATURN, 78, 205, 27),
    TITANIA(4, URANUS, 29, 30, 98),
    OBERON(4, URANUS, 46, 220, 98),
    TRITON(5, NEPTUNE, 36, 305, 157),
    CHARON(3, PLUTO, 12, 100, 119),
    KUIPER(1, 0, 0);

    static final int ATLAS_ROWS = KUIPER.ordinal();
    static final double AU = 250;
    final int side;
    final int legacySide;
    final Celestial primary;
    final double radius;
    final double phase;
    final double tilt;

    Celestial(int oldSize, double au, double phase) {
        this(oldSize, (int) Math.round(oldSize * 2.5), null, au * AU, phase, 0);
    }

    Celestial(int side, Celestial primary, double radius, double phase, double tilt) {
        this(side, side, primary, radius, phase, tilt);
    }

    Celestial(int legacySide, int side, Celestial primary, double radius, double phase, double tilt) {
        this.legacySide = legacySide;
        this.side = side;
        this.primary = primary;
        this.radius = radius;
        this.phase = Math.toRadians(phase);
        this.tilt = Math.toRadians(tilt);
    }

    boolean fragment() {
        return this == ASTEROID || this == ICE || this == KUIPER;
    }

    // Compensate for compressing the moons' orbits into the host's solar tidal field.
    // Any nearby player structure experiences the same extra acceleration.
    double localGravity(double distanceSquared) {
        double range = switch (this) {
            case EARTH, MARS -> 20;
            case JUPITER -> 110;
            default -> 0;
        };
        if (range == 0 || distanceSquared >= 4 * range * range) return 0;
        double falloff = Math.min(1, 2 - Math.sqrt(distanceSquared) / range);
        // Keep Earth and Mars light enough to avoid destabilising the inner planets.
        double nearMultiplier = this == JUPITER ? 3 : 62.5;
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
