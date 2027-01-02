package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import lvjia.nadir.client.rail.MinecartView;
import net.minecraft.client.renderer.entity.MinecartRenderer;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecartRenderer.class)
abstract class PlanetMinecartRenderMixin {
    private static final String RENDER = "render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    private static final String AXIS = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;";

    // Keep vanilla rendering the cart, payload, outline, hurt wobble and name. Replace only its
    // world-Y wheelbase and heading. The initial pushPose has already isolated the cart model.
    @WrapOperation(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;getPos(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 sampleTrack(AbstractMinecart cart, double x, double y, double z, Operation<Vec3> vanilla,
                             @Local(argsOnly=true) PoseStack stack, @Local(argsOnly=true, ordinal=0) float yaw,
                             @Local(argsOnly=true, ordinal=1) float partial, @Share("wheels") LocalRef<MinecartView.Pose> wheels) {
        var p = MinecartView.sample(cart,x,y,z,partial,yaw);
        if (p == null) return vanilla.call(cart,x,y,z);
        wheels.set(p);
        var shift = p.shift();
        stack.translate(shift.x,shift.y,shift.z);
        stack.mulPose(new Quaternionf(MinecartView.basis(p.face())));
        return null;
    }

    @ModifyExpressionValue(method = RENDER, at = @At(value="INVOKE",target=AXIS,ordinal=0))
    private Quaternionf railHeading(Quaternionf vanilla,@Share("wheels") LocalRef<MinecartView.Pose> wheels) {
        return wheels.get() == null ? vanilla : Axis.YP.rotationDegrees(wheels.get().yaw());
    }
    @ModifyExpressionValue(method = RENDER, at = @At(value="INVOKE",target=AXIS,ordinal=1))
    private Quaternionf railSlope(Quaternionf vanilla,@Share("wheels") LocalRef<MinecartView.Pose> wheels) {
        return wheels.get() == null ? vanilla : Axis.ZP.rotationDegrees(wheels.get().bank());
    }
}
