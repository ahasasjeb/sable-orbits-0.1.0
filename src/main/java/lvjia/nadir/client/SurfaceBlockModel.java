package lvjia.nadir.client;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.data.ModelData;
import java.util.List;

/** Rotate baked positions AND directional quad buckets. AO, culling, light and
 * tint calculation now see the same physical face as the player. Never mutate
 * a baked model or tag world-dependent state into a block-state/model cache. */
public final class SurfaceBlockModel extends BakedModelWrapper<BakedModel> {
    public final SurfaceFrame frame;
    private static final List<Cache<List<BakedQuad>,List<BakedQuad>>> FACES = java.util.Arrays.stream(SurfaceFrame.values())
            .map(f -> CacheBuilder.newBuilder().maximumSize(2048).weakKeys().<List<BakedQuad>,List<BakedQuad>>build()).toList();
    public SurfaceBlockModel(BakedModel model, SurfaceFrame frame) { super(model); this.frame=frame; }
    @Override public List<BakedQuad> getQuads(BlockState s, Direction face, RandomSource rng, ModelData data, RenderType layer) {
        var quads=originalModel.getQuads(s,face==null?null:frame.toLocal(face),rng,data,layer);
        if (quads.isEmpty()) return quads;
        var cache = FACES.get(frame.ordinal());
        // Guava's map.computeIfAbsent takes its segment's write lock even on a hit.
        var known = cache.getIfPresent(quads);
        return known != null ? known : cache.asMap().computeIfAbsent(quads,
                qs -> qs.stream().map(q -> rotate(q, frame)).toList());
    }

    public static BakedQuad rotate(BakedQuad quad, SurfaceFrame frame) {
        int[] data=quad.getVertices().clone();
        for(int i=0;i<4;i++) {
            int k=i*IQuadTransformer.STRIDE+IQuadTransformer.POSITION;
            var p=frame.rotate(Float.intBitsToFloat(data[k])-.5,Float.intBitsToFloat(data[k+1])-.5,Float.intBitsToFloat(data[k+2])-.5);
            data[k]=Float.floatToRawIntBits((float)(p.x+.5)); data[k+1]=Float.floatToRawIntBits((float)(p.y+.5));
            data[k+2]=Float.floatToRawIntBits((float)(p.z+.5));
            int n=i*IQuadTransformer.STRIDE+IQuadTransformer.NORMAL, v=data[n];
            var normal=frame.rotate((byte)v,(byte)(v>>8),(byte)(v>>16));
            data[n]=(v&0xff000000) | ((int)normal.x&255) | (((int)normal.y&255)<<8) | (((int)normal.z&255)<<16);
        }
        return new BakedQuad(data,quad.getTintIndex(),frame.toPlot(quad.getDirection()),quad.getSprite(),quad.isShade(),quad.hasAmbientOcclusion());
    }
}
