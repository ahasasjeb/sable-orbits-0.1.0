package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetDaylight;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Mob.class)
abstract class PlanetBurnMixin {
    @Redirect(method = "isSunBurnTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isDay()Z"))
    private boolean faceDaylight(Level level) {
        return PlanetDaylight.isDay(level, ((Mob) (Object) this).blockPosition());
    }
}
