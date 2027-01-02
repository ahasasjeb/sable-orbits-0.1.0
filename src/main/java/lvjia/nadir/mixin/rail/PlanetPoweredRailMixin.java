package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.rail.RailChart;
import lvjia.nadir.world.rail.PlanetCartScope;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PoweredRailBlock.class)
abstract class PlanetPoweredRailMixin {
    // Rotate both of vanilla's candidate offsets (same level / one lower).
    // Distance limit, rail polarity, slope and axis tests remain vanilla's.
    @WrapOperation(method = "findPoweredRailSignal", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/PoweredRailBlock;isSameRailWithPower(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ZILnet/minecraft/world/level/block/state/properties/RailShape;)Z"))
    private boolean powerNeighbor(PoweredRailBlock rail, Level level, BlockPos vanilla, boolean forward, int depth,
                                  RailShape shape, Operation<Boolean> original, @Local(argsOnly = true) BlockPos from) {
        if (!PlanetCartScope.stockRail(rail.defaultBlockState()))
            return original.call(rail, level, vanilla, forward, depth, shape);
        var chart = RailChart.at(level, from);
        var q = chart.fold(from, vanilla);
        return chart.contains(q) && (chart.frame()==SurfaceFrame.TOP || PlanetCartScope.stockRail(level.getBlockState(q)))
                && original.call(rail, level, q, forward, depth, shape);
    }

    @ModifyExpressionValue(method = "updateState", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;")})
    private BlockPos notifySupport(BlockPos vanilla, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos p,
                                   @Local(argsOnly = true) BlockState state) {
        return PlanetCartScope.stockRail(state) ? RailChart.at(level, p).fold(p, vanilla) : vanilla;
    }
}
