package lvjia.nadir.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SurfaceFrameTest {
    @Test void directionsOffsetsVerticesAndBoxBoundsShareOneRightHandedFrame() {
        var p=new BlockPos(17,-4,329);
        var half=Shapes.box(0,0,0,1,.5,1);
        for (var f: SurfaceFrame.values()) {
            for(var d:Direction.values()) assertEquals(d, f.toLocal(f.toPlot(d)));
            assertEquals(p.relative(f.east,-2).relative(f.up,5).relative(f.south,3),f.offset(p,-2,5,3));
            var v=f.rotate(-2,5,3);
            assertEquals(f.offset(p,-2,5,3), p.offset((int)v.x,(int)v.y,(int)v.z));
            var box=SurfaceBlocks.orient(half,f).bounds();
            assertEquals(.5,box.max(f.up.getAxis())-box.min(f.up.getAxis()));
            assertEquals(f.up.getAxisDirection()==Direction.AxisDirection.POSITIVE?0:.5,box.min(f.up.getAxis()));
        }
    }
}
