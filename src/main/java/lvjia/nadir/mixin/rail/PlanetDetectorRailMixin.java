package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.RailChart;
import lvjia.nadir.world.rail.PlanetCartScope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DetectorRailBlock;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(DetectorRailBlock.class)
abstract class PlanetDetectorRailMixin {
    @ModifyExpressionValue(method = "getInteractingMinecartOfType", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/DetectorRailBlock;getSearchBB(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/AABB;"))
    private AABB occupancy(AABB vanilla, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos p) {
        // Sable's entity getter projects this plot-space box into the live pose.
        return PlanetCartScope.stockRail(((DetectorRailBlock)(Object)this).defaultBlockState())
                ? RailChart.orientBox(vanilla,p,SurfaceFrame.at(level,p)) : vanilla;
    }

    @ModifyVariable(method = "getDirectSignal", at = @At("HEAD"), argsOnly = true)
    private Direction strongSignal(Direction query, @Local(argsOnly = true) BlockGetter level, @Local(argsOnly = true) BlockPos p) {
        return PlanetCartScope.stockRail(((DetectorRailBlock)(Object)this).defaultBlockState())
                ? SurfaceFrame.at(level, p).toLocal(query) : query;
    }

    @ModifyExpressionValue(method = "checkPressed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos notifySupport(BlockPos vanilla, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos p) {
        return PlanetCartScope.stockRail(((DetectorRailBlock)(Object)this).defaultBlockState())
                ? RailChart.at(level, p).fold(p, vanilla) : vanilla;
    }
}
