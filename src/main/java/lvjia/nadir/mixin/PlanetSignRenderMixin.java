package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A real placed sign's text AND wood model share the same local frame.
 * Sign-edit GUI draws its own model in screen space and must stay unchanged. */
@Mixin(SignRenderer.class)
abstract class PlanetSignRenderMixin {
    @Inject(method="renderSignWithText",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/blockentity/SignRenderer;translateSign(Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/world/level/block/state/BlockState;)V"))
    private void standInChart(CallbackInfo ci,@Local(argsOnly=true) SignBlockEntity sign,@Local(argsOnly=true) PoseStack pose) {
        var block=sign.getBlockState().getBlock();
        if (!(block instanceof StandingSignBlock || block instanceof WallSignBlock) || sign.getLevel()==null) return;
        var f=SurfaceFrame.at(sign.getLevel(),sign.getBlockPos());
        if(f==SurfaceFrame.TOP) return;
        pose.translate(.5,.5,.5);
        var axes=new Matrix3f().setColumn(0,axis(f.east)).setColumn(1,axis(f.up)).setColumn(2,axis(f.south));
        pose.mulPose(new Quaternionf().setFromNormalized(axes));
        pose.translate(-.5,-.5,-.5);
    }

    @org.spongepowered.asm.mixin.Unique
    private static Vector3f axis(Direction dir) {
        return new Vector3f(dir.getStepX(),dir.getStepY(),dir.getStepZ());
    }
}
