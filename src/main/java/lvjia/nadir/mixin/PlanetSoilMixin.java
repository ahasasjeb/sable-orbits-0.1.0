package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Preserve each block's own soil/tag/light/water checks and NeoForge soil hooks.
 * Change where those checks look, not their result. */
@Mixin({BushBlock.class,CropBlock.class,MushroomBlock.class,BambooStalkBlock.class,BambooSaplingBlock.class,
        SugarCaneBlock.class,CactusBlock.class,CarpetBlock.class,SnowLayerBlock.class,DoublePlantBlock.class,
        SmallDripleafBlock.class, DoorBlock.class, CakeBlock.class, CandleCakeBlock.class, StandingSignBlock.class, CandleBlock.class, BaseTorchBlock.class, SeaPickleBlock.class, PitcherCropBlock.class, BigDripleafBlock.class, BigDripleafStemBlock.class})
abstract class PlanetSoilMixin {
    @Redirect(method="canSurvive",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos root(BlockPos pos,@Local(argsOnly=true) LevelReader level) {
        return pos.relative(SurfaceFrame.at(level,pos).down);
    }
}

@Mixin({BushBlock.class,CropBlock.class,MushroomBlock.class,BambooStalkBlock.class,BambooSaplingBlock.class,
        SugarCaneBlock.class,CactusBlock.class,SmallDripleafBlock.class,PitcherCropBlock.class,BigDripleafBlock.class})
abstract class PlanetSoilFaceMixin {
    @ModifyArg(method="canSurvive",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;canSustainPlant(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/neoforged/neoforge/common/util/TriState;"),index=2)
    private Direction soilTop(Direction old,@Local(argsOnly=true) LevelReader level,@Local(argsOnly=true) BlockPos pos) {
        return SurfaceFrame.at(level,pos).up;
    }
}
