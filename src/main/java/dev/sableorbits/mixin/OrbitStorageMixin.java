package dev.sableorbits.mixin;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableNBTUtils;
import dev.sableorbits.SableOrbits;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import java.util.List;
import java.util.UUID;

/** Keep velocity in the same snapshot as the plot, including the Sun's very slow reflex motion. */
@Mixin(value = SubLevelSerializer.class, remap = false)
abstract class OrbitStorageMixin {
    @Inject(method = "serialize", at = @At("RETURN"))
    private static void saveMotion(ServerSubLevel body, List<UUID> dependencies, CallbackInfoReturnable<CompoundTag> result) {
        if (!SableOrbits.isSpace(body.getLevel())) return;
        RigidBodyHandle handle = RigidBodyHandle.of(body);
        if (handle == null) return;
        CompoundTag tag = result.getReturnValue();
        tag.put("linear_velocity", SableNBTUtils.writeVector3d(handle.getLinearVelocity(new Vector3d())));
        tag.put("angular_velocity", SableNBTUtils.writeVector3d(handle.getAngularVelocity(new Vector3d())));
    }

    @ModifyArgs(method = "fullyLoad", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;addLinearAndAngularVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"))
    private static void restoreMotion(Args args, ServerLevel level, SubLevelData data) {
        if (!SableOrbits.isSpace(level)) return;
        CompoundTag tag = data.fullTag();
        args.set(1, SableNBTUtils.readVector3d(tag.getCompound("linear_velocity")));
        args.set(2, SableNBTUtils.readVector3d(tag.getCompound("angular_velocity")));
    }
}
