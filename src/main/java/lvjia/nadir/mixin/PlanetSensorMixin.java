package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetDaylight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(DaylightDetectorBlock.class)
abstract class PlanetSensorMixin {
    @Redirect(method = "updateSignalStrength", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getSkyDarken()I"))
    private static int faceLight(Level level, BlockState state, Level world, BlockPos pos) {
        return PlanetDaylight.skyDarken(level, pos);
    }

    @Redirect(method = "updateSignalStrength", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getSunAngle(F)F"))
    private static float faceAngle(Level level, float partial, BlockState state, Level world, BlockPos pos) {
        return PlanetDaylight.sensorAngle(level, pos, partial);
    }
}
