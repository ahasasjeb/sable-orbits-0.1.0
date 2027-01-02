package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.client.SurfaceBlockModel;
import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ModelBlockRenderer.class)
abstract class PlanetPlantRenderMixin {
    private static final String DRAW = "tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/client/resources/model/BakedModel;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;JI"
            + "Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V";
    @ModifyVariable(method=DRAW, at=@At("HEAD"), argsOnly=true)
    private BakedModel surfaceModel(BakedModel model,@Local(argsOnly=true) BlockAndTintGetter view,@Local(argsOnly=true) BlockState s,@Local(argsOnly=true) BlockPos pos) {
        if (!SurfaceBlocks.upright(s)) return model;
        var f=SurfaceFrame.at(view,pos);
        return f==SurfaceFrame.TOP ? model : new SurfaceBlockModel(model,f);
    }

    @ModifyVariable(method=DRAW, at=@At("HEAD"), argsOnly=true)
    private long variation(long seed, @Local(argsOnly=true) BlockState state, @Local(argsOnly=true) BlockPos p,
                           @Local(argsOnly=true) BlockAndTintGetter view) {
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock ||
                state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock) ||
                state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)
                != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) return seed;
        var f=SurfaceFrame.at(view,p);
        return f == SurfaceFrame.TOP ? seed : net.minecraft.util.Mth.getSeed(p.relative(f.down));
    }

    @ModifyExpressionValue(method=DRAW, at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;getOffset(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 surfacePlantOffset(Vec3 offset,@Local(argsOnly=true) BakedModel model) {
        return model instanceof SurfaceBlockModel local && offset!=Vec3.ZERO ? local.frame.rotate(offset.x,offset.y,offset.z) : offset;
    }
}


// A section mesh is built from a buffered region rather than Level directly.
// In-world models and the corresponding shape/light-occlusion queries must
// resolve the same planet. Do not use Minecraft.getInstance().level for previews.
@Mixin(RenderChunkRegion.class)
abstract class PlanetRenderRegionMixin implements SurfaceFrame.View {
    @Shadow @Final protected Level level;
    @Shadow @Final private int minChunkX;
    @Shadow @Final private int minChunkZ;
    @Unique private SurfaceFrame.View sableOrbits$frameSnapshot;

    // Both 1.21.1 constructors funnel through this NeoForge snapshot overload.
    @Inject(method="<init>(Lnet/minecraft/world/level/Level;II[Lnet/minecraft/client/renderer/chunk/RenderChunk;Lit/unimi/dsi/fastutil/longs/Long2ObjectFunction;)V",at=@At("RETURN"))
    private void snapshot(CallbackInfo ci) {
        sableOrbits$frameSnapshot=SurfaceFrame.sectionView(level,minChunkX,minChunkZ);
    }
    @Override public SurfaceFrame sableOrbits$surfaceFrame(BlockPos pos) {
        return sableOrbits$frameSnapshot.sableOrbits$surfaceFrame(pos);
    }
}
