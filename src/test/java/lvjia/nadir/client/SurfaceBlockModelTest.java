package lvjia.nadir.client;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceBlockModelTest {
    @Test void grassTopKeepsItsFourCornersUvTintAndPhysicalNormalOnEveryFace() {
        int stride=IQuadTransformer.STRIDE;
        int[] data=new int[4*stride];
        for (int k=0;k<4;k++) {
            int i=k*stride+IQuadTransformer.POSITION;
            data[i]=Float.floatToIntBits(k<2?0:1);
            data[i+1]=Float.floatToIntBits(1);
            data[i+2]=Float.floatToIntBits(k==0||k==3?0:1);
            data[k*stride+IQuadTransformer.NORMAL]=127<<8;
            data[k*stride+IQuadTransformer.UV0]=Float.floatToIntBits(k+.25F);
        }
        var original=new BakedQuad(data,2,Direction.UP,null,false,true);
        int[] snapshot=data.clone();
        for (var f : SurfaceFrame.values()) {
            var quad=SurfaceBlockModel.rotate(original,f);
            assertEquals(f.up,quad.getDirection());
            assertEquals(2,quad.getTintIndex());
            assertFalse(quad.isShade()); assertTrue(quad.hasAmbientOcclusion());
            for (int k=0;k<4;k++) {
                var v=quad.getVertices();
                int i=k*stride+IQuadTransformer.POSITION;
                double n=f.up.getAxis().choose(Float.intBitsToFloat(v[i]),Float.intBitsToFloat(v[i+1]),Float.intBitsToFloat(v[i+2]));
                assertEquals(f.up.getAxisDirection()==Direction.AxisDirection.POSITIVE?1:0,n);
                int normal=v[k*stride+IQuadTransformer.NORMAL];
                assertEquals(127*f.up.getStepX(),(byte)normal);
                assertEquals(127*f.up.getStepY(),(byte)(normal>>>8));
                assertEquals(127*f.up.getStepZ(),(byte)(normal>>>16));
                assertEquals(data[k*stride+IQuadTransformer.UV0],v[k*stride+IQuadTransformer.UV0]);
            }
        }
        assertArrayEquals(snapshot,data);
    }
    @Test void terrainRendererRequestsTheLocalCullBucketForThePhysicalFace() {
        var byDirection = new java.util.EnumMap<Direction, java.util.List<BakedQuad>>(Direction.class);
        for (var local : Direction.values()) {
            var q = new BakedQuad(new int[4*IQuadTransformer.STRIDE], local.ordinal(), local, null,true,true);
            byDirection.put(local, java.util.List.of(q));
        }
        var model = new net.minecraft.client.resources.model.SimpleBakedModel(java.util.List.of(),byDirection,
                true,true,true,null,null,null);
        for (var f : SurfaceFrame.values()) {
            var radial = new SurfaceBlockModel(model,f);
            for (var physical : Direction.values()) {
                var quads = radial.getQuads(null,physical,net.minecraft.util.RandomSource.create(12),
                        net.neoforged.neoforge.client.model.data.ModelData.EMPTY,null);
                assertEquals(f.toLocal(physical).ordinal(),quads.getFirst().getTintIndex(),"wrong source cull bucket");
                assertEquals(physical,quads.getFirst().getDirection(),"wrong AO/light face");
            }
        }
    }
}
