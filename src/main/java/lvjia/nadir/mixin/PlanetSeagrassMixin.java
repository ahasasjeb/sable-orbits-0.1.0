package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SeagrassBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SeagrassBlock.class)
abstract class PlanetSeagrassMixin {
    @Redirect(method = "performBonemeal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos upperHalf(BlockPos pos, @Local(argsOnly = true) ServerLevel level) {
        return pos.relative(SurfaceFrame.at(level, pos).up);
    }
}
