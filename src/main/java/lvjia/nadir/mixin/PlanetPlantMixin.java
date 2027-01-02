package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({BushBlock.class, TallSeagrassBlock.class, GrowingPlantBlock.class})
abstract class PlanetPlantMixin {
    @Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
    private void seabed(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (!SurfaceFrame.aquaticPlant(state)) return;
        var frame = SurfaceFrame.at(level, pos);
        if (frame == SurfaceFrame.TOP) return;
        var below = pos.relative(frame.down);
        var support = level.getBlockState(below);
        if (state.is(Blocks.TALL_SEAGRASS) && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) {
            result.setReturnValue(support.is(Blocks.TALL_SEAGRASS)
                    && support.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER);
            return;
        }
        boolean kelp = state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT);
        result.setReturnValue(kelp && (support.is(Blocks.KELP) || support.is(Blocks.KELP_PLANT))
                || !support.is(Blocks.MAGMA_BLOCK) && support.isFaceSturdy(level, below, frame.up));
    }
}

// Let vanilla handle breaking, scheduling water ticks and converting kelp tips.
// These methods compare the changed neighbour with a fixed growth direction.
@Mixin({DoublePlantBlock.class, DoorBlock.class, CakeBlock.class, CandleCakeBlock.class, StandingSignBlock.class, WallSignBlock.class, LanternBlock.class, BaseTorchBlock.class, WallTorchBlock.class, RedstoneWallTorchBlock.class, CocoaBlock.class, AttachedStemBlock.class, BigDripleafBlock.class, BigDripleafStemBlock.class, VineBlock.class, GrowingPlantHeadBlock.class, GrowingPlantBodyBlock.class})
abstract class PlanetPlantUpdateMixin {
    @ModifyVariable(method = "updateShape", at = @At("HEAD"), argsOnly = true)
    private Direction plantNeighbour(Direction direction,
                                     @Local(argsOnly = true) LevelAccessor level,
                                     @Local(argsOnly = true, ordinal = 0) BlockPos pos) {
        // Each target compares the changed neighbour with a local vertical direction.
        return SurfaceFrame.at(level, pos).toLocal(direction);
    }
}
