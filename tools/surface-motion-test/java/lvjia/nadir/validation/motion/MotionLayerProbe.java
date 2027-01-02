package lvjia.nadir.validation.motion;

import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.Nadir;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid=Nadir.ID,value=Dist.CLIENT)
public final class MotionLayerProbe {
    @SubscribeEvent public static void layers(EntityRenderersEvent.AddLayers e){
        if(!MotionRun.RUN && !"minecart".equals(System.getenv("NADIR_QA_CASE")))return;
        for(var skin:e.getSkins()){
            PlayerRenderer renderer=e.getSkin(skin);
            renderer.addLayer(new RenderLayer<AbstractClientPlayer,PlayerModel<AbstractClientPlayer>>(renderer){
                @Override public void render(PoseStack poses,MultiBufferSource buffers,int light,AbstractClientPlayer p,float phase,float amount,float partial,float age,float yaw,float pitch){
                    MotionClient.model(p,poses,getParentModel());
                    lvjia.nadir.planetqa.cart.CartViewCheck.drewRider(p,poses,getParentModel());
                }
            });
        }
    }
}
