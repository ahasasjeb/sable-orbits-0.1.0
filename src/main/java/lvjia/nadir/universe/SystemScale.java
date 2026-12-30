package lvjia.nadir.universe;

/** Layout of a generated solar system. Saved once; existing physical plots are never rescaled in place. */
public enum SystemScale {
    LEGACY(375), EXPANDED(512);

    private final double au;
    private final double length;
    private final double mass;

    SystemScale(double au) {
        this.au = au;
        length = au / 250.0; // orbit and cube-length units used by the original presets
        double growth = au / 375.0;
        mass = 4096 * growth * growth * growth;
    }

    public double au() { return au; }
    double length(double reference) { return reference * length; }
    public double massScale() { return mass; }
    int roundedSide(int reference) { return reference > 0 ? (int) Math.round(length(reference)) : reference; }

    public int side(Celestial body) { return this == LEGACY ? body.legacySide : body.side; }

    /** Distance from the primary's center, not height above its surface. */
    public double apoapsis(Celestial body) {
        if (body.orbit == null) throw new IllegalArgumentException("No preset orbit for " + body.id());
        double axis = this == LEGACY ? body.legacyAxis : body.orbit.axis();
        return axis * (1 + body.orbit.eccentricity());
    }
}
