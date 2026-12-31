package lvjia.nadir.mixin;

import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.world.level.Level;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Airfoils use Sable's pressure query in addition to the scene's passive damping. */
@Mixin(value = DimensionPhysicsData.class, remap = false)
abstract class PlanetPressureMixin {
    @Inject(method = "getAirPressure", at = @At("HEAD"), cancellable = true)
    private static void localPressure(Level level, Vector3dc point, CallbackInfoReturnable<Double> result) {
        if (!PlanetaryWorld.isSurface(level)) return;
        var surface = PlanetAtlas.near(level, point.x(), point.y(), point.z());
        result.setReturnValue(surface == null ? 0 : Atmosphere.atAltitude(surface.planet().type(),
                surface.altitude() * lvjia.nadir.universe.OrbitMath.KM_PER_BLOCK).pressureBar());
    }
}
