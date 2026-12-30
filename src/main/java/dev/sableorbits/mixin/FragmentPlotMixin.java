package dev.sableorbits.mixin;

import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dev.sableorbits.universe.FragmentPieces;
import dev.sableorbits.universe.OrbitPrecision;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLevelPlot.class, remap = false)
abstract class FragmentPlotMixin implements FragmentPieces.Plot, OrbitPrecision.Plot {
    @Unique
    private OrbitPrecision sableOrbits$motion;

    @Override
    public OrbitPrecision sableOrbits$motion() {
        return sableOrbits$motion;
    }

    @Override
    public void sableOrbits$motion(OrbitPrecision motion) {
        sableOrbits$motion = motion;
    }

    @Unique
    private FragmentPieces sableOrbits$pieces;

    @Override
    public FragmentPieces sableOrbits$pieces() {
        return sableOrbits$pieces;
    }

    @Override
    public void sableOrbits$pieces(FragmentPieces pieces) {
        sableOrbits$pieces = pieces;
    }

    @Inject(method = "onBlockChange", at = @At("TAIL"))
    private void updatePieces(BlockPos pos, BlockState state, CallbackInfo ci) {
        if (sableOrbits$pieces != null) sableOrbits$pieces.changed(pos, state);
    }
}
