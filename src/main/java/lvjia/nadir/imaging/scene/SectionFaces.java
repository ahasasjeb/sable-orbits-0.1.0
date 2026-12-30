package lvjia.nadir.imaging.scene;

import lvjia.nadir.imaging.CameraFrame;

import java.util.Arrays;
import java.util.List;

/** Greedy, coplanar, material-preserving meshing within one section. A sea is not 4,096 tinted boxes. */
final class SectionFaces {
    // +Z,+X,-Z,-X,+Y,-Y; a positive face is on the high side of its block.
    static final int[] DX = {0,1,0,-1,0,0}, DY = {0,0,0,0,1,-1}, DZ = {1,0,-1,0,0,0};
    record Tile(BlockAppearance.Material material, float lower, float height) {
        Tile(BlockAppearance.Material material, float height) { this(material, 0, height); }

        static Tile fluidSide(BlockAppearance.Material material, float height, float neighborHeight) {
            // Only the upper cell's exposed interval is a surface; equal fluid levels meet
            // seamlessly. The renderer blends this one surface, not two interior faces.
            return height > neighborHeight ? new Tile(material, neighborHeight, height) : null;
        }
    }
    private final Tile[][] planes = new Tile[6][4096];
    // Track which 16x16 layers received tiles. Keep the original face/slot order.
    private final int[] activeLayers = new int[6];
    private boolean any;

    void put(int face, int x, int y, int z, Tile tile) {
        int layer, u, v;
        if (face == 0 || face == 2) { layer = z; u = x; v = y; }
        else if (face == 1 || face == 3) { layer = x; u = z; v = y; }
        else { layer = y; u = x; v = z; }
        planes[face][layer * 256 + v * 16 + u] = tile;
        activeLayers[face] |= 1 << layer;
        any = true;
    }
    void flush(int sx, int sy, int sz, SceneView.Pose pose, List<CameraFrame.Cube> out) {
        if (!any) return;
        for (int face = 0; face < 6; face++) {
            Tile[] p = planes[face];
            int layers = activeLayers[face];
            activeLayers[face] = 0;
            for (; layers != 0; layers &= layers - 1) {
                int start = Integer.numberOfTrailingZeros(layers) << 8;
                for (int i = start; i < start + 256; i++) {
                    var tile = p[i];
                    if (tile == null) continue;
                    int layer = i >> 8, u = i & 15, v = i >> 4 & 15;
                    int w = 1, h = 1;
                    while (u + w < 16 && tile.equals(p[i + w])) w++;
                    // A partial-height side (the top of a fluid column) leaves a gap above it.
                    if (face >= 4 || (tile.lower == 0 && tile.height == 1)) {
                        more: while (v + h < 16) {
                            for (int j = 0; j < w; j++) if (!tile.equals(p[i + h * 16 + j])) break more;
                            h++;
                        }
                    }
                    for (int j = 0; j < h; j++) Arrays.fill(p, i + j * 16, i + j * 16 + w, null);
                    double ht = face < 4 ? h - 1 + tile.height - tile.lower : tile.height;
                    double x, y, z, hx, hy, hz;
                    if (face == 0 || face == 2) {
                        x = sx + u + w * .5; y = sy + v + tile.lower + ht * .5; z = sz + layer + .5;
                        hx = w * .5; hy = ht * .5; hz = .5;
                    } else if (face == 1 || face == 3) {
                        x = sx + layer + .5; y = sy + v + tile.lower + ht * .5; z = sz + u + w * .5;
                        hx = .5; hy = ht * .5; hz = w * .5;
                    } else {
                        x = sx + u + w * .5; y = sy + layer + ht * .5; z = sz + v + h * .5;
                        hx = w * .5; hy = ht * .5; hz = h * .5;
                    }
                    var m = tile.material;
                    out.add(new CameraFrame.Cube(pose.world(x, y, z), pose.rotation, pose.half(hx, hy, hz),
                            -1, m.color(), m.luminous(), m.opacity(), 1 << face, m.thermal()));
                }
            }
        }
        any = false;
    }
}
