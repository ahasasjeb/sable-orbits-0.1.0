package lvjia.nadir.client;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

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
    @Test void hitsShareGeometryButAnEqualFreshBucketStillBelongsToTheCurrentModel() {
        var original = new BakedQuad(new int[4*IQuadTransformer.STRIDE], 2, Direction.UP, null, false, true);
        var fixed = List.of(original);
        var model = new SimpleBakedModel(fixed, Map.of(),
                true, true, true, null, null, null) {
            @Override public List<BakedQuad> getQuads(BlockState state,
                    Direction face, RandomSource rng, ModelData data,
                    RenderType layer) {
                // Resource-pack and mod models need not return the same list on repeated calls.
                return face == null ? fixed : new ArrayList<>(fixed);
            }
        };
        var radial = new SurfaceBlockModel(model, SurfaceFrame.RIGHT);
        var rng = RandomSource.create(12);
        var data = ModelData.EMPTY;
        var first = radial.getQuads(null, null, rng, data, null);
        assertSame(first, radial.getQuads(null, null, rng, data, null));
        var fresh = radial.getQuads(null, Direction.EAST, rng, data, null);
        assertNotSame(first, fresh);
        assertNotSame(fresh, radial.getQuads(null, Direction.EAST, rng, data, null));
        assertArrayEquals(first.getFirst().getVertices(), fresh.getFirst().getVertices());
        assertEquals(Direction.EAST, fresh.getFirst().getDirection());
    }

    @Test void terrainRendererRequestsTheLocalCullBucketForThePhysicalFace() {
        var byDirection = new EnumMap<Direction, List<BakedQuad>>(Direction.class);
        for (var local : Direction.values()) {
            var q = new BakedQuad(new int[4*IQuadTransformer.STRIDE], local.ordinal(), local, null,true,true);
            byDirection.put(local, List.of(q));
        }
        var model = new SimpleBakedModel(List.of(),byDirection,
                true,true,true,null,null,null);
        for (var f : SurfaceFrame.values()) {
            var radial = new SurfaceBlockModel(model,f);
            for (var physical : Direction.values()) {
                var quads = radial.getQuads(null,physical,RandomSource.create(12),
                        ModelData.EMPTY,null);
                assertEquals(f.toLocal(physical).ordinal(),quads.getFirst().getTintIndex(),"wrong source cull bucket");
                assertEquals(physical,quads.getFirst().getDirection(),"wrong AO/light face");
            }
        }
    }
}
