package lvjia.nadir.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import lvjia.nadir.client.FluidVertices;
import lvjia.nadir.world.FluidView;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockRenderDispatcher.class)
abstract class PlanetLiquidRenderMixin {
    @Redirect(method = "renderLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/LiquidBlockRenderer;tesselate(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void surfaceLiquid(LiquidBlockRenderer renderer, BlockAndTintGetter region, BlockPos pos,
                               VertexConsumer vertices, BlockState state, FluidState fluid) {
        var frame = SurfaceFrame.at(Minecraft.getInstance().level, pos);
        if (frame != SurfaceFrame.TOP) {
            region = new FluidView(region, pos, frame);
            vertices = new FluidVertices(vertices, pos, frame);
        }
        renderer.tesselate(region, pos, vertices, state, fluid);
    }
}
