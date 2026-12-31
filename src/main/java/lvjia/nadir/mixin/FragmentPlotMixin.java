package lvjia.nadir.mixin;

import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import lvjia.nadir.universe.FragmentPieces;
import lvjia.nadir.universe.OrbitPrecision;
import net.minecraft.core.BlockPos;
import lvjia.nadir.world.PlanetTerrain;
import lvjia.nadir.world.EarthTerrain;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerLevelPlot.class, remap = false)
abstract class FragmentPlotMixin implements FragmentPieces.Plot, OrbitPrecision.Plot, PlanetTerrain.Mass {
    @Unique private double sableOrbits$calibration;
    @Unique private boolean sableOrbits$earth;

    @Override public boolean sableOrbits$earth() { return sableOrbits$earth; }
    @Override public double sableOrbits$calibration() { return sableOrbits$calibration; }
    @Override public void sableOrbits$calibration(double value) { sableOrbits$calibration = value; }

    @Inject(method = "save", at = @At("RETURN"))
    private void saveCore(CallbackInfoReturnable<CompoundTag> result) {
        if (sableOrbits$earth) {
            result.getReturnValue().putBoolean("nadir_earth", true);
            EarthTerrain.transferBiomes((ServerLevelPlot) (Object) this, result.getReturnValue(), true);
        }
        if (sableOrbits$calibration != 0) result.getReturnValue().putDouble("nadir_core", sableOrbits$calibration);
    }

    @Inject(method = "load", at = @At("HEAD"))
    private void loadCore(CompoundTag tag, CallbackInfo ci) {
        sableOrbits$calibration = tag.getDouble("nadir_core");
        sableOrbits$earth = tag.getBoolean("nadir_earth");
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void loadBiomes(CompoundTag tag, CallbackInfo ci) {
        if (sableOrbits$earth) EarthTerrain.transferBiomes((ServerLevelPlot) (Object) this, tag, false);
    }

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
