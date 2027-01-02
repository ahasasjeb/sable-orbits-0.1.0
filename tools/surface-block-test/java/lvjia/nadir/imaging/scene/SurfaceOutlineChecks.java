package lvjia.nadir.imaging.scene;

import lvjia.nadir.imaging.CameraFrame;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;

/** Exercise the real detached CPU camera's server-outline sampler against frozen state. */
public final class SurfaceOutlineChecks {
    private SurfaceOutlineChecks() {}
    public static void check(ServerLevel level, BlockPos center) {
        var volume = new FrozenVolume(new SceneView.Pose(null),level.getMinBuildHeight(),level.getHeight(),
                null,null,null,false,center);
        var slab = Blocks.OAK_SLAB.defaultBlockState();
        for (var f : SurfaceFrame.values()) {
            var sample = BlockAppearance.sample(slab,volume,center.relative(f.up,10));
            var bounds=sample.boxes().getFirst();
            double min=bounds.min(f.up.getAxis()), max=bounds.max(f.up.getAxis());
            double expected=f.up.getAxisDirection()==net.minecraft.core.Direction.AxisDirection.POSITIVE?0:.5;
            if (Math.abs(max-min-.5)>1e-7 || Math.abs(min-expected)>1e-7)
                throw new IllegalStateException("frozen camera outline on "+f+": "+bounds);
        }
        cachedMesh(level);
    }

    /** The same state on six faces in one mesh, including TOP. Never register this tiny test chunk. */
    private static void cachedMesh(ServerLevel level) {
        var c = new BlockPos(8, 72, 8);
        var pose = new SceneView.Pose(null);
        var volume = new FrozenVolume(pose, level.getMinBuildHeight(), level.getHeight(), null, null, null, false, c);
        var chunk = new LevelChunk(level, new ChunkPos(c));
        var section = chunk.getSection(chunk.getSectionIndex(c.getY()));
        var slab = Blocks.OAK_SLAB.defaultBlockState();
        for (var f : SurfaceFrame.values()) {
            var p = c.relative(f.up, 5);
            section.setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15, slab);
        }
        var eye = new Vector3d(8.5, 72.5, 40.5);
        volume.capture(chunk, new SceneView(eye, new Quaterniond(), 80, 60, 75), level, new SceneCapture.Budget(65536));
        var cubes = new ArrayList<CameraFrame.Cube>();
        volume.mesh(cubes, CameraFrame.Band.OPTICAL, eye);
        if (cubes.size() != 6) throw new IllegalStateException("Expected six detached slab meshes, got " + cubes.size());
        for (var f : SurfaceFrame.values()) {
            var p = c.relative(f.up, 5);
            var up = f.up;
            var expected = new Vector3d(p.getX() + .5, p.getY() + .5, p.getZ() + .5)
                    .sub(up.getStepX() * .25, up.getStepY() * .25, up.getStepZ() * .25);
            var half = new Vector3d(.5).setComponent(up.getAxis().ordinal(), .25);
            if (cubes.stream().noneMatch(box -> box.center().equals(expected) && box.half().equals(half)))
                throw new IllegalStateException("Shared appearance escaped its gravity face: " + f);
        }
    }
}
