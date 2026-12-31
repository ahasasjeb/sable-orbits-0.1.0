package lvjia.nadir.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;

/** LiquidBlockRenderer emits section-relative coordinates without a PoseStack. */
public final class FluidVertices extends VertexConsumerWrapper {
    private final float cx, cy, cz;
    private final Direction right, top, front;

    public FluidVertices(VertexConsumer parent, BlockPos pos, SurfaceFrame frame) {
        super(parent);
        cx = (pos.getX() & 15) + .5f;
        cy = (pos.getY() & 15) + .5f;
        cz = (pos.getZ() & 15) + .5f;
        right = frame.toLocal(Direction.EAST);
        top = frame.toLocal(Direction.UP);
        front = frame.toLocal(Direction.SOUTH);
    }

    private static float component(Direction direction, float x, float y, float z) {
        float value = switch (direction.getAxis()) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        };
        return value * direction.getAxisDirection().getStep();
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        x -= cx;
        y -= cy;
        z -= cz;
        return super.addVertex(cx + component(right, x, y, z), cy + component(top, x, y, z),
                cz + component(front, x, y, z));
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        return super.setNormal(component(right, x, y, z), component(top, x, y, z), component(front, x, y, z));
    }
}
