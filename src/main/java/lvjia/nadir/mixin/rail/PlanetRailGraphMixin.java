package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.RailChart;
import lvjia.nadir.world.rail.PlanetCartScope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RailState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Leave vanilla/NeoForge in charge of curves, slopes, neighbor degree,
 * redstone switch priority and block updates. Change only the chart it measures in. */
@Mixin(RailState.class)
abstract class PlanetRailGraphMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pos;
    @Shadow @Final private List<BlockPos> connections;
    @Shadow private BlockState state;
    @Unique private RailChart nadir$chart;

    @Inject(method = "updateConnections", at = @At("HEAD"))
    private void chart(RailShape shape, CallbackInfo ci) {
        // Called by the original constructor after it sets level and pos.
        if (nadir$chart == null) nadir$chart = PlanetCartScope.stockRail(state) ? RailChart.at(level, pos) : RailChart.FLAT;
    }

    @Inject(method = "updateConnections", at = @At("RETURN"))
    private void endpoints(RailShape shape, CallbackInfo ci) {
        if (nadir$chart.center() == null) return;
        for (int i = connections.size()-1; i >= 0; --i) {
            var q = nadir$chart.fold(pos, connections.get(i));
            if (!nadir$chart.contains(q)) connections.remove(i);
            else connections.set(i, q);
        }
    }

    @ModifyExpressionValue(method = {"place", "connectTo", "countPotentialConnections"}, at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;north()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;south()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;west()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;east()Lnet/minecraft/core/BlockPos;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;")})
    private BlockPos tangentNeighbor(BlockPos vanilla) {
        return nadir$chart.fold(pos, vanilla);
    }

    @WrapOperation(method = {"hasRail", "getRail", "place", "connectTo"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos above(BlockPos p, Operation<BlockPos> original) {
        var f = nadir$chart.frame();
        return f == SurfaceFrame.TOP ? original.call(p) : p.relative(f.up);
    }

    @WrapOperation(method = {"hasRail", "getRail"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos below(BlockPos p, Operation<BlockPos> original) {
        var f = nadir$chart.frame();
        return f == SurfaceFrame.TOP ? original.call(p) : p.relative(f.down);
    }

    @WrapOperation(method = {"hasRail", "place", "connectTo"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BaseRailBlock;isRail(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ownFace(Level level, BlockPos p, Operation<Boolean> original) {
        return nadir$chart.contains(p) && original.call(level, p)
                && (nadir$chart.frame() == SurfaceFrame.TOP || PlanetCartScope.stockRail(level.getBlockState(p)));
    }

    @WrapOperation(method = "getRail", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ownState(Level level, BlockPos p, Operation<BlockState> original) {
        if (!nadir$chart.contains(p)) return Blocks.AIR.defaultBlockState();
        var candidate = original.call(level, p);
        return nadir$chart.frame() == SurfaceFrame.TOP || PlanetCartScope.stockRail(candidate)
                ? candidate : Blocks.AIR.defaultBlockState();
    }

    // A mod's own graph still inspects the original world axes; do not let it
    // insert those endpoints into our rotated stock rail graph.
    @Inject(method = {"connectsTo", "canConnectTo"}, at = @At("HEAD"), cancellable = true)
    private void cannotMixAxes(RailState other, CallbackInfoReturnable<Boolean> out) {
        if (nadir$chart.frame() != SurfaceFrame.TOP && !PlanetCartScope.stockRail(other.getState()))
            out.setReturnValue(false);
    }

    @Inject(method = "hasConnection", at = @At("HEAD"), cancellable = true)
    private void sameColumn(BlockPos other, CallbackInfoReturnable<Boolean> out) {
        var vertical = nadir$chart.frame().up.getAxis();
        if (vertical == Direction.Axis.Y) return;
        for (var endpoint : connections) if (RailChart.sameColumn(endpoint, other, vertical)) {
            out.setReturnValue(true);
            return;
        }
        out.setReturnValue(false);
    }
}
