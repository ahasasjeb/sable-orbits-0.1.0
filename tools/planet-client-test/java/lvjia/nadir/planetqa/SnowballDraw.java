package lvjia.nadir.planetqa;

import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.Nadir;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;

/** Test-only observer. Preserve the original item model, transforms, geometry and draw. */
@EventBusSubscriber(modid=Nadir.ID,bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class SnowballDraw {
    @SubscribeEvent public static void model(ModelEvent.ModifyBakingResult e) {
        if(!SnowballInputServer.ENABLED || !"observer".equals(System.getenv("NADIR_QA_ROLE")))return;
        var key=ModelResourceLocation.inventory(ResourceLocation.withDefaultNamespace("snowball"));
        e.getModels().computeIfPresent(key,(id,source)->{
            SnowballInputClient.modelInstalled();
            return new BakedModelWrapper<BakedModel>(source) {
                @Override public BakedModel applyTransform(ItemDisplayContext ctx,PoseStack poses,boolean left) {
                    if(ctx==ItemDisplayContext.GROUND)SnowballInputClient.groundDraw();
                    return super.applyTransform(ctx,poses,left);
                }
            };
        });
    }
}
