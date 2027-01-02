package lvjia.nadir.world;

import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import net.minecraft.world.level.block.state.BlockState;

/** Native Sable bakery extension; state-only callers continue to use its ordinary cache. */
public interface SurfaceNativeCollider {
    /** Inputs of the already-cached stock collider, including callback identity. */
    record Material(double friction, double volume, double restitution, boolean liquid, BlockSubLevelCollisionCallback callback) {}
    boolean nadir$hasOrientableShape(BlockState state);
    RapierVoxelColliderData nadir$variant(BlockState state, SurfaceFrame frame, RapierVoxelColliderData original);
}
