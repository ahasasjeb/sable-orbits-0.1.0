package lvjia.nadir.planetqa.cart.mixin;
import lvjia.nadir.planetqa.cart.CartViewCheck;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.MinecartRenderer;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(MinecartRenderer.class)
abstract class CartModelProbe {
    private static final String RENDER="render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";
    @Inject(method=RENDER,at=@At("HEAD"))
    private void observeBase(AbstractMinecart cart,float yaw,float partial,PoseStack ps,MultiBufferSource buffers,int light,CallbackInfo ci){
        CartViewCheck.beforeCart(cart,ps);
    }
    @Inject(method=RENDER,at=@At(value="INVOKE",target="Lnet/minecraft/client/model/EntityModel;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"))
    private void observeGeometry(AbstractMinecart cart,float yaw,float partial,PoseStack ps,MultiBufferSource buffers,int light,CallbackInfo ci){
        CartViewCheck.drewCart(cart,ps);
    }
}
