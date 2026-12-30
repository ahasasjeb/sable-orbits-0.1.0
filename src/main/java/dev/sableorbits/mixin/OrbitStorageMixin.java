package dev.sableorbits.mixin;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableNBTUtils;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.universe.OrbitPrecision;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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
        CompoundTag tag = result.getReturnValue();
        OrbitPrecision motion = ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion();
        if (motion != null) tag.putLongArray("sable_orbits_motion", motion.encode());
        boolean hasLinear = tag.contains("linear_velocity", Tag.TAG_COMPOUND);
        boolean hasAngular = tag.contains("angular_velocity", Tag.TAG_COMPOUND);
        if (hasLinear && hasAngular) return;
        RigidBodyHandle handle = RigidBodyHandle.of(body);
        if (handle == null) return;
        // Sable already stored the fast motions; fill in the ones below its thresholds.
        Vector3d velocity = new Vector3d();
        if (!hasLinear) tag.put("linear_velocity", SableNBTUtils.writeVector3d(handle.getLinearVelocity(velocity)));
        if (!hasAngular) tag.put("angular_velocity", SableNBTUtils.writeVector3d(handle.getAngularVelocity(velocity)));
    }

    @Inject(method = "fullyLoad", at = @At("RETURN"))
    private static void restoreFraction(ServerLevel level, SubLevelData data, CallbackInfoReturnable<ServerSubLevel> result) {
        ServerSubLevel body = result.getReturnValue();
        if (body == null || !SableOrbits.isSpace(level)) return;
        CompoundTag tag = data.fullTag();
        if (!tag.contains("sable_orbits_motion", Tag.TAG_LONG_ARRAY)) return;
        var handle = RigidBodyHandle.of(body);
        if (handle == null) return;
        OrbitPrecision motion = OrbitPrecision.restore(tag.getLongArray("sable_orbits_motion"),
                body.logicalPose().position(), handle.getLinearVelocity(new Vector3d()));
        ((OrbitPrecision.Plot) body.getPlot()).sableOrbits$motion(motion);
    }

    @ModifyArgs(method = "fullyLoad", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/physics/PhysicsPipeline;addLinearAndAngularVelocity(Ldev/ryanhcode/sable/api/physics/PhysicsPipelineBody;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)V"))
    private static void restoreMotion(Args args, ServerLevel level, SubLevelData data) {
        if (!SableOrbits.isSpace(level)) return;
        CompoundTag tag = data.fullTag();
        if (tag.contains("linear_velocity", Tag.TAG_COMPOUND)) {
            var value = SableNBTUtils.readVector3d(tag.getCompound("linear_velocity"));
            args.set(1, value.isFinite() ? value : new Vector3d());
        }
        if (tag.contains("angular_velocity", Tag.TAG_COMPOUND)) {
            var value = SableNBTUtils.readVector3d(tag.getCompound("angular_velocity"));
            args.set(2, value.isFinite() ? value : new Vector3d());
        }
    }
}
