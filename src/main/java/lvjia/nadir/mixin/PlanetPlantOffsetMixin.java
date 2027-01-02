package lvjia.nadir.mixin;

import lvjia.nadir.world.SurfaceBlocks;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** OffsetType.XZ/XYZ seed on a column, not a 3-D point. Key by the two tangent
 * coordinates so both halves of a peony and every bamboo segment line up.
 * Only wrap Minecraft's two known built-in offset functions. A mod's custom
 * function still receives the real reader and real plot position. */
@Mixin(BlockBehaviour.Properties.class)
abstract class PlanetPlantOffsetMixin {
    @Shadow private BlockBehaviour.OffsetFunction offsetFunction;
    @Inject(method="offsetType",at=@At("RETURN"))
    private void localColumn(BlockBehaviour.OffsetType type, CallbackInfoReturnable<BlockBehaviour.Properties> ci) {
        var vanilla=offsetFunction;
        if (vanilla==null) return;
        offsetFunction=(state,reader,p) -> {
            if (!SurfaceBlocks.upright(state)) return vanilla.evaluate(state,reader,p);
            var f=SurfaceFrame.at(reader,p);
            if(f==SurfaceFrame.TOP) return vanilla.evaluate(state,reader,p);
            var column=new BlockPos(SurfaceFrame.component(f.east,p.getX(),p.getY(),p.getZ()),0,
                    SurfaceFrame.component(f.south,p.getX(),p.getY(),p.getZ()));
            return vanilla.evaluate(state,reader,column);
        };
    }
}
