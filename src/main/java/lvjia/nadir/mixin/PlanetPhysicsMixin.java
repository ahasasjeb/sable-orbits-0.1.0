package lvjia.nadir.mixin;

import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import lvjia.nadir.world.PlanetaryWorld;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Ground and orbit share a Rapier scene. Apply gravity and air drag per body instead. */
@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
abstract class PlanetPhysicsMixin {
    @ModifyArgs(method = "initialize", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;init(Lorg/joml/Vector3dc;D)V"))
    private void separateFields(Args args) {
        var system = (SubLevelPhysicsSystem) (Object) this;
        if (!PlanetaryWorld.isSurface(system.getLevel())) return;
        args.set(0, new Vector3d());
        args.set(1, 0.0);
    }
}
