package dev.sableorbits.thruster;

import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer;
import dev.sableorbits.SableOrbits;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class ThrusterClient {
    @SubscribeEvent
    public static void screens(RegisterMenuScreensEvent event) {
        event.register(Thrusters.MENU.get(), ThrusterScreen::new);
    }

    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Thrusters.ENTITY.get(), context -> (engine, partial, stack, buffers, light, overlay) -> {
            var state = engine.getBlockState();
            var input = state.getValue(ThrusterBlock.FACING).getOpposite();
            var shaft = CachedBuffers.partialFacing(AllPartialModels.SHAFT_HALF, state, input);
            KineticBlockEntityRenderer.renderRotatingBuffer(engine, shaft, stack, buffers.getBuffer(RenderType.cutoutMipped()), light);
        });
    }

    @SubscribeEvent
    public static void ponder(FMLClientSetupEvent event) {
        event.enqueueWork(() -> PonderIndex.addPlugin(new ThrusterPonder()));
    }
}
