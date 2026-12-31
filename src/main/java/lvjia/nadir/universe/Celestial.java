package lvjia.nadir.universe;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import lvjia.nadir.universe.OrbitMath.Elements;
import lvjia.nadir.universe.OrbitMath.Spin;
import net.minecraft.core.BlockPos;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static lvjia.nadir.universe.OrbitMath.Elements.satellite;
import static lvjia.nadir.universe.OrbitMath.Elements.solar;

/**
 * Mean radii (km), GM (km³/s²), pole RA/Dec and prime meridian (degrees), spin (days).
 * Osculating elements a, e, i, Ω, ω, M from JPL Horizons, JD 2451545.0 TDB,
 * ecliptic J2000. Solar a is in AU, satellite a in km. Planet positions
 * describe system barycentres. GM values are for the individual bodies.
 * Sources: ssd.jpl.nasa.gov/{horizons,planets/phys_par.html,sats/phys_par},
 * NAIF gm_de440.tpc and pck00011.tpc. Unmeasured prime meridians start at zero.
 */
public enum Celestial {
    SUN(695700, 132_712_440_041.27942, new Spin(286.13, 63.87, 84.176, 25.38), null),
    MERCURY(2439.4, 22_031.8685514, new Spin(281.0103, 61.4155, 329.5988, 58.6462),
            solar(0.38709821218416, 0.205630293371, 7.0050143033, 48.330538552, 29.1242816574, 174.795882917)),
    VENUS(6051.8, 324_858.592, new Spin(272.76, 67.16, 160.2, -243.018),
            solar(0.72332692747965, 0.00675578625189, 3.3945896491, 76.6783741165, 55.1859670294, 50.114771874)),
    EARTH(6371.0084, OrbitMath.EARTH_GM, new Spin(0, 90, 190.147, 0.99726968),
            solar(0.99999642724417, 0.0167023622243, 0.0001034624, 140.2921798842, 322.6257524989, 357.5452038219)),
    MARS(3389.5, 42_828.37362069909, new Spin(317.68085, 52.88644, 176.05, 1.02595676),
            solar(1.5236789922985, 0.0933151015605, 1.8498764557, 49.562006454, 286.5373814059, 19.3564834844)),
    CERES(469.7, 62.62888864441, new Spin(291.418, 66.764, 170.65, 0.37809042),
            solar(2.7664960199944, 0.0783756264716, 10.5833604581, 80.494357473, 73.9228627429, 6.1766545132)),
    JUPITER(69911, 126_686_531.9003704, new Spin(268.0572, 64.49581, 284.95, 0.41354),
            solar(5.2042666307234, 0.0487748776253, 1.3046253728, 100.4916213526, 275.0660120162, 18.8184678934)),
    SATURN(58232, 37_931_206.23436167, new Spin(40.589, 83.537, 38.9, 0.44401),
            solar(9.5820171742365, 0.0557233946575, 2.485250441, 113.6429621252, 336.0136248889, 320.3478507552)),
    URANUS(25362, 5_793_951.256527211, new Spin(257.311, -15.175, 203.81, -0.71833),
            solar(19.229416604778, 0.0444055255843, 0.7725675264, 73.9894163013, 96.5416690462, 142.9557518353)),
    NEPTUNE(24622, 6_835_103.145462294, new Spin(299.33374, 42.95036, 249.978, 0.67125),
            solar(30.103639649715, 0.0112151429358, 1.7679863486, 131.7938660577, 265.6489453998, 267.7657251278)),
    PLUTO(1188.3, 869.6138177608748, new Spin(132.993, -6.163, 302.695, 6.387222),
            solar(39.264337417457, 0.24467451232, 17.1513643963, 110.2869297418, 113.7629024885, 15.02326915)),
    ASTEROID,
    ICE,

    // TNO radii and masses include estimates. Haumea uses the occultation volume
    // (Ortiz et al. 2017); Eris follows the measured Dysnomia pole and synchronous period.
    HAUMEA(797.5, 264.413, new Spin(282.9, -9.7, 0, 3.9154 / 24),
            solar(42.909257660867, 0.199920949578, 28.2061417669, 121.9332385932, 240.5907776702, 189.5952699212)),

    // Makemake's pole remains uncertain. Adopt the ecliptic pole and JPL's mass estimate.
    MAKEMAKE(714, 206.9033, new Spin(270, 66.560709, 0, 22.8266 / 24),
            solar(45.372057783067, 0.16452329033, 29.0001855392, 79.2749060739, 296.2809991935, 139.7201624508)),
    ERIS(1163, 1098.9, new Spin(36.17, 44.51, 0, 15.785899),
            solar(68.13986865233, 0.43250509831, 43.7405056421, 36.128520741, 150.844809645, 194.2903409988)),

    // Horizons satellite elements are planet-centred and already include the
    // primary's tilt with respect to the ecliptic, even for retrograde systems.
    MOON(1737.4, 4902.80011845755, new Spin(266.85757, 65.64327, 38.3213, 27.321661), EARTH,
            satellite(381874.52484999, 0.0631472168509, 5.2402730003, 123.9580554372, 308.9226727207, 146.6732747775)),
    PHOBOS(11.08, 0.0007087546066894452, new Spin(318.01278, 53.94542, 35.1877444, 360 / 1128.84475928), MARS,
            satellite(9378.6103284445, 0.0146984185197, 26.0567019588, 84.8151424406, 342.7848642391, 189.8224342279)),
    DEIMOS(6.2, 0.00009615569648120313, new Spin(319.03715, 52.46339, 79.39932954, 360 / 285.16188899), MARS,
            satellite(23458.182511614, 0.000329962487824, 27.5693698039, 83.6692666259, 211.8947925262, 5.0939508135)),
    IO(1821.49, 5959.915466180539, new Spin(267.95699, 64.52058, 200.39, 360 / 203.4889538), JUPITER,
            satellite(422036.43148446, 0.00471568892135, 2.2126177636, 336.8524452086, 66.1648850028, 335.153206479)),
    EUROPA(1560.8, 3202.712099607295, new Spin(268.03979, 64.96125, 36.022, 360 / 101.3747235), JUPITER,
            satellite(671248.49769022, 0.00981282357558, 1.7909712097, 332.6287323572, 254.6471423731, 345.4110367698)),
    GANYMEDE(2631.2, 9887.832752719638, new Spin(268.50684, 64.43615, 44.064, 360 / 50.3176081), JUPITER,
            satellite(1070497.4810193, 0.00145721529267, 2.2141480418, 343.1728455275, 319.8078127226, 277.0487684461)),
    CALLISTO(2410.3, 7179.283402579837, new Spin(268.21959, 64.68209, 259.51, 360 / 21.5710715), JUPITER,
            satellite(1882772.9538751, 0.00743943460095, 2.0169162209, 337.9426103461, 16.1268949789, 85.1188885808)),
    ENCELADUS(252.1, 7.210366688598896, new Spin(40.66, 83.52, 6.32, 360 / 262.7318996), SATURN,
            satellite(238419.86884413, 0.00635159735021, 28.0520231055, 169.5065956329, 135.4830251985, 6.9533984748)),
    TITAN(2574.76, 8978.137095521046, new Spin(39.4827, 83.4279, 186.5855, 360 / 22.5769768), SATURN,
            satellite(1221934.8009132, 0.0286006625643, 27.7183388731, 169.2391602866, 164.4091285734, 163.4361974944)),
    TITANIA(788.9, 226.9437003741248, new Spin(257.33473, -14.83554, 77.74, -360 / 41.3514316), URANUS,
            satellite(436292.67559516, 0.00247900031715, 97.8183683838, 167.6178145946, 202.1167721066, 74.4167755429)),
    OBERON(761.4, 205.3234302535623, new Spin(257.27286, -15.13014, 6.77, -360 / 26.7394932), URANUS,
            satellite(583549.94405102, 0.00055232448474, 97.8758529604, 167.7555265636, 254.0067252061, 93.4962909433)),
    TRITON(1352.6, 1428.495462910464, new Spin(298.45088, 20.30236, 296.53, -360 / 61.2572637), NEPTUNE,
            satellite(354766.06192534, 0.000146107909588, 130.2614060073, 215.8591103702, 91.171381194, 343.4606712123)),
    CHARON(606, 105.8799888601881, new Spin(132.993, -6.163, 122.695, 6.387222), PLUTO,
            satellite(19595.762041243, 0.000161067279094, 112.8908097641, 227.3916867009, 172.5855027165, 148.6651344828)),
    KUIPER,
    TROJAN,

    // These six small bodies have terrain in the planetary preset. The
    // flight lab also has their original irregular demonstration models.
    BENNU(0.244, 4.892e-9, new Spin(85.45218, -60.3678, 0, 4.296061 / 24), null,
            solar(1.1289233624679, 0.204652172901, 6.0255363146, 2.1785444862, 65.6719263332, 35.4180166292), false),
    EROS(8.42, 0.0004463, new Spin(11.35, 17.22, 326.07, 360 / 1639.38864745), null,
            solar(1.4583394078241, 0.222758546382, 10.8284405087, 304.4156610726, 178.6458706145, 57.6923252709), false),

    // Pre-DART fit: Naidu et al. 2020, a=1.19 km. With only an upper bound
    // e < 0.03, take its midpoint and an illustrative phase. Split the mass
    // implied by the 11.9215 h period using the two volume-equivalent diameters.
    DIDYMOS(0.3805, 3.583885899e-8, new Spin(89.10634, -67.49795, 0, 2.2593 / 24), null,
            solar(1.6420776147874, 0.383187727829, 3.3965190648, 73.4477846285, 318.8861705364, 65.7525617775), false),
    DIMORPHOS(0.0755, 2.799826025e-10, new Spin(89.10634, -67.49795, 0, 11.9215 / 24), DIDYMOS,
            satellite(1.19, 0.015, 179, 20, 0, 30), false),
    VESTA(261.385, 17.28823287917151, new Spin(309.031, 42.235, 285.39, 360 / 1617.3329428), null,
            solar(2.3615349347391, 0.0900224456194, 7.1339358284, 103.9514370845, 149.5866679599, 341.0238343839), false),

    // Arrokoth's GM is estimated from 3210 km³ at 235 kg/m³.
    ARROKOTH(9.15, 5.0347e-5, new Spin(317.5, -24.9, 0, 15.918 / 24), null,
            solar(44.073712958125, 0.0397168437753, 2.4483989758, 159.2027822227, 189.4428790567, 278.0873839113), false),

    // Additional moons follow the original cube-map atlas rows.
    MIMAS(198.2, 2.503488768152587, new Spin(41.26277, 85.04849, 333.46, 360 / 381.994555), SATURN,
            satellite(186036.82239039, 0.0217563484642, 27.0026576137, 172.0569449519, 108.725383806, 37.3980577511)),
    TETHYS(531.1, 41.21352885489587, new Spin(32.29507, 82.97483, 8.95, 360 / 190.6979085), SATURN,
            satellite(294980.25308526, 0.000969877876868, 27.2207290901, 167.9977256764, 158.0570744865, 350.3828192477)),
    DIONE(561.4, 73.11607172482067, new Spin(40.66, 83.52, 357.6, 360 / 131.5349316), SATURN,
            satellite(377652.17848186, 0.0029283601451, 28.0413951057, 169.4701967861, 164.9353995421, 332.0565629314)),
    RHEA(763.5, 153.9417519146563, new Spin(39.58819, 83.21161, 235.16, 360 / 79.6900478), SATURN,
            satellite(527225.25273155, 0.000800214972431, 28.2414173758, 168.9842022221, 165.7818213737, 206.9021112955)),
    IAPETUS(734.3, 120.5151060137642, new Spin(318.16001, 75.03, 355.2, 360 / 4.5379572), SATURN,
            satellite(3562566.5568116, 0.0278624916202, 17.2382043946, 139.6917551277, 229.6583954051, 208.0175928163)),
    MIRANDA(235.8, 4.3195168992321, new Spin(261.75638, -15.96256, 30.7, -360 / 254.6906892), URANUS,
            satellite(129871.75510171, 0.00150979856664, 97.2541539196, 172.0875833033, 261.0221270815, 62.0618911986)),
    ARIEL(578.9, 83.46344431770477, new Spin(257.18961, -14.94338, 156.22, -360 / 142.8356681), URANUS,
            satellite(190941.34697919, 0.00152081232887, 97.7193192281, 167.6455486423, 45.3567415675, 152.794368248)),
    UMBRIEL(584.7, 85.09338094489388, new Spin(257.26613, -14.97492, 108.05, -360 / 86.8688923), URANUS,
            satellite(266012.1887487, 0.00417016514564, 97.6660672375, 167.6381821496, 334.9516684491, 271.2233789529)),
    PROTEUS(208, 2.583422379120727, new Spin(299.21336, 42.43213, 93.38, 360 / 320.7654228), NEPTUNE,
            satellite(117674.79760313, 0.00049493035396, 28.9916368118, 48.2795020587, 326.8036455838, 283.6240862259)),
    // Nereid is an irregular moon. Its GM uses the NASA fact sheet mass
    // estimate of 3e19 kg. The pole is a thermal-model fit (Kiss et al. 2016).
    NEREID(170, 2.00229, new Spin(322.40881, -14.81425, 0, 11.594 / 24), NEPTUNE,
            satellite(5511154.829107, 0.750650937406, 5.0605532417, 319.5912156887, 297.0020523243, 215.6255522627)),
    SATELLITE;

    public static final int ATLAS_ROWS = KUIPER.ordinal();
    public static final double AU = 149_597_870.7 / OrbitMath.KM_PER_BLOCK;
    private static final Map<String, Celestial> BY_ID = new HashMap<>();

    static {
        for (Celestial type : values()) BY_ID.put(type.id(), type);
    }

    public static Celestial byId(String id) {
        Celestial type = BY_ID.get(id);
        if (type == null) throw new IllegalArgumentException("Unknown celestial body: " + id);
        return type;
    }

    /** Face width in orbital units. Satellites and belt fragments use their own plots. */
    public final double side;
    public final double coreMass;
    public final Celestial primary;
    final Elements orbit;
    private final Spin spin;
    private final double radiusKm;
    private final double gm;
    private final boolean minor;
    private final String id = name().toLowerCase(Locale.ROOT);

    Celestial() {
        this(0, 0, null, null, null, false);
    }

    Celestial(double radiusKm, double gm, Spin spin, Elements orbit) {
        this(radiusKm, gm, spin, null, orbit, true);
    }

    Celestial(double radiusKm, double gm, Spin spin, Celestial primary, Elements orbit) {
        this(radiusKm, gm, spin, primary, orbit, true);
    }

    Celestial(double radiusKm, double gm, Spin spin, Celestial primary, Elements orbit, boolean major) {
        this.radiusKm = radiusKm;
        this.gm = gm;
        this.spin = spin;
        this.primary = primary;
        this.orbit = orbit;
        side = diameter();
        minor = !major && gm > 0;
        coreMass = gm / OrbitMath.EARTH_GM * OrbitMath.EARTH_MASS;
    }

    /** Leave enough cells for the ice, ocean and rock inside small icy moons. */
    public static final double TERRAIN_KM = 100;
    public int width() {
        int minimum = this == MIMAS || this == ENCELADUS || this == MIRANDA ? 7 : 3;
        return side == 0 ? 0 : Math.clamp(2 * (int) Math.floor(radiusKm / TERRAIN_KM) + 1, minimum, 127);
    }

    /** The 1-bar diameter still sets the optical size and orbital clearance.
     * Only the dense central region of a giant carries colliding voxels. */
    public int solidRadius() {
        return switch (this) {
            case JUPITER -> 14;
            case SATURN -> 18;
            case URANUS -> 12;
            case NEPTUNE -> 15;
            default -> width() / 2;
        };
    }

    /** Resolve the photosphere at its astronomical scale beyond the playable Sun. */
    public double opticalWidth(double width, double distance) {
        if (this != SUN || width == side) return width;
        // The apparent angle must still decrease monotonically on departure.
        double scale = Math.pow(Math.max(1, distance / (4 * width)), .75);
        return Math.min(side, width * scale);
    }

    public double blockMass(boolean core) {
        int width = 2 * solidRadius() + 1;
        int volume = width * width * width;
        if (this == SUN) {
            int inside = width - 8;
            // Four strata and three intersecting 3x3 ribs joining the core.
            volume -= inside * inside * inside - (27 * inside - 54);
        }
        return core ? coreMass * .5 : coreMass * .5 / (volume - 1);
    }

    Elements physicalOrbit() {
        if (primary == null) return orbit;
        // Swept corner radii bound the rotated boxes even when the poles are inclined.
        double clearance = (width() + primary.width()) * Math.sqrt(3) * .5;
        if (this == DEIMOS) {
            double inner = PHOBOS.physicalOrbit().axis() * (1 + PHOBOS.eccentricity());
            clearance = Math.max(clearance, inner + (width() + PHOBOS.width()) * Math.sqrt(3) * .5);
        }
        if (orbit.axis() * (1 - orbit.eccentricity()) > clearance) return orbit;
        double axis = (clearance + 1) / (1 - orbit.eccentricity());
        return new Elements(axis, orbit.eccentricity(), orbit.inclination(), orbit.node(),
                orbit.argumentOfPeriapsis(), orbit.meanAnomaly());
    }

    public double radiusKm() { return radiusKm; }
    public double gmKm3s2() { return gm; }
    public double diameter() { return 2 * radiusKm / OrbitMath.KM_PER_BLOCK; }
    public double semiMajorAxisKm() { return orbit == null ? 0 : orbit.axis() * OrbitMath.KM_PER_BLOCK; }
    /** Axis in blocks of the actual planetary-preset trajectory, including close-moon clearance. */
    public double planetaryAxis() { return orbit == null ? 0 : physicalOrbit().axis(); }

    public double eccentricity() { return orbit == null ? 0 : orbit.eccentricity(); }
    public double inclinationDegrees() { return orbit == null ? 0 : Math.toDegrees(orbit.inclination()); }
    public double rotationDays() { return spin == null ? 0 : spin.period(); }

    public double orbitalPeriodDays() {
        if (orbit == null) return 0;
        double mu = gm + (primary == null ? SUN : primary).gm;
        if (primary == null) {
            for (Celestial moon : values()) if (moon.primary == this) mu += moon.gm;
        }
        double axis = semiMajorAxisKm();
        return Math.TAU * Math.sqrt(axis * axis * axis / mu) / 86_400;
    }

    Quaterniond initialOrientation() {
        return spin == null ? new Quaterniond() : spin.orientation();
    }

    double spinRate() {
        if (spin == null) return 0;
        // Prograde X → Z rotation in Minecraft is about -Y.
        return -Math.TAU / (OrbitMath.DAY_SECONDS * spin.period());
    }

    public double obliquityDegrees() {
        if (spin == null) return 0;
        var pole = spin.orientation().transform(new Vector3d(0, Math.signum(spin.period()), 0));
        var normal = new Vector3d(0, 1, 0);
        if (orbit != null) orbit.plane().transform(normal);
        return Math.toDegrees(normal.angle(pole));
    }

    public String id() { return id; }

    /** The optical atlas is fixed. Match uncharted satellite surfaces by their dominant material. */
    public int textureIndex() {
        return switch (this) {
            case MIMAS, RHEA -> MOON.ordinal();
            case TETHYS, DIONE -> ENCELADUS.ordinal();
            case IAPETUS, PROTEUS -> CALLISTO.ordinal();
            case MIRANDA, ARIEL -> TITANIA.ordinal();
            case UMBRIEL, NEREID -> OBERON.ordinal();
            case BENNU, EROS, DIDYMOS, DIMORPHOS, VESTA, ARROKOTH -> CERES.ordinal();
            default -> ordinal();
        };
    }

    public boolean belt() {
        return this == ASTEROID || this == KUIPER;
    }

    public boolean fragment() {
        return belt() || this == ICE || this == TROJAN;
    }

    public boolean namedAsteroid() {
        return minor;
    }

    public double surfaceGravityRatio() {
        if (radiusKm == 0) return 0;
        double ratio = EARTH.radiusKm / radiusKm;
        return gm / EARTH.gm * ratio * ratio;
    }

    /** Approximate Hill radius at periapsis, in blocks. Gravity itself is continuous. */
    public double gravityRange() {
        // The Sun has no simulated primary. Jiang & Tremaine (2010) give a
        // Galactic Jacobi radius of 1.7 pc for two solar masses near the Sun.
        if (this == SUN) return 1.7 * 206_264.806 * AU / Math.cbrt(2);
        if (orbit == null) return 0;
        double host = (primary == null ? SUN : primary).gm;
        return orbit.axis() * (1 - orbit.eccentricity()) * Math.cbrt(gm / (3 * host));
    }

    /** Two-body escape speed from the given centre distance in orbital blocks/s. */
    public double escapeSpeed(double mass, double radius) {
        return Math.sqrt(2 * OrbitMath.SOLAR_G * mass / Math.max(radius, diameter() * 0.5));
    }

    public static Vector3d center(SubLevel body, Pose3dc pose) {
        BlockPos anchor = body.getPlot().getCenterBlock();
        var point = new Vector3d(anchor.getX() + 0.5, anchor.getY() + 0.5, anchor.getZ() + 0.5);
        return OrbitalSpace.global(body, pose.transformPosition(point));
    }
}
