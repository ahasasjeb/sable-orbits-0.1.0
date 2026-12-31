package lvjia.nadir.world;

import lvjia.nadir.universe.Celestial;

/** Immutable snapshots shared by the integrated server and the loading screen. */
public record GenerationProgress(String stage, Celestial body, int index, int completed, int total) {
    public static final long BODY_COUNT = java.util.Arrays.stream(Celestial.values())
            .filter(type -> type.coreMass > 0).count();
    private static volatile GenerationProgress current = new GenerationProgress("spawn", null, 0, 0, 0);

    public static GenerationProgress current() {
        return current;
    }

    public static void stage(String stage) {
        current = new GenerationProgress(stage, null, 0, 0, 0);
    }

    public static void beginBody(Celestial body, int index) {
        current = new GenerationProgress("body", body, index, 0, 0);
    }

    public static void step(String stage, int completed, int total) {
        var body = current;
        current = new GenerationProgress(stage, body.body, body.index, completed, total);
    }
}
