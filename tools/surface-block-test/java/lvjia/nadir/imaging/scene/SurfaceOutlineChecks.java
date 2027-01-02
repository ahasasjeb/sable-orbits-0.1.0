package lvjia.nadir.imaging.scene;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/** Exercise the real detached CPU camera's server-outline sampler with no live Level. */
public final class SurfaceOutlineChecks {
    private SurfaceOutlineChecks() {}
    public static void check(BlockPos center, int height, int minY) {
        var volume = new FrozenVolume(new SceneView.Pose(null),minY,height,null,null,null,false,center);
        var slab = Blocks.OAK_SLAB.defaultBlockState();
        for (var f : SurfaceFrame.values()) {
            var sample = BlockAppearance.sample(slab,volume,center.relative(f.up,10));
            var bounds=sample.boxes().getFirst();
            double min=bounds.min(f.up.getAxis()), max=bounds.max(f.up.getAxis());
            double expected=f.up.getAxisDirection()==net.minecraft.core.Direction.AxisDirection.POSITIVE?0:.5;
            if (Math.abs(max-min-.5)>1e-7 || Math.abs(min-expected)>1e-7)
                throw new IllegalStateException("frozen camera outline on "+f+": "+bounds);
        }
    }
}
