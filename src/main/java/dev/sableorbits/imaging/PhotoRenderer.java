package dev.sableorbits.imaging;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.sableorbits.SableOrbits;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class PhotoRenderer implements BlockEntityRenderer<PhotoPrint.Print> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PhotoPrint.ENTITY.get(), context -> new PhotoRenderer());
    }

    // RenderType memoizes texture names. Reuse a bounded set of names and
    // lazily allocate at most 128 cached RGBA textures (~7 MiB on the GPU).
    private static final int CAPACITY = 128;
    private static final ResourceLocation[] IDS = new ResourceLocation[CAPACITY];
    private static final ResourceLocation STREAM = ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "dynamic/photo/stream");
    private static final PhotoTextureSlots<PhotoPrint.Pixels> textures =
            new PhotoTextureSlots<>(CAPACITY, (slot, photo) -> upload(id(slot), photo));
    private static boolean streamed;

    private static ResourceLocation id(int slot) {
        if (IDS[slot] == null) IDS[slot] = ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "dynamic/photo/" + slot);
        return IDS[slot];
    }

    @SubscribeEvent
    public static void beginFrame(RenderFrameEvent.Pre event) {
        textures.beginFrame();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        var manager = Minecraft.getInstance().getTextureManager();
        for (int slot = 0; slot < textures.size(); slot++) manager.release(id(slot));
        if (streamed) manager.release(STREAM);
        textures.clear();
        streamed = false;
    }

    private static void upload(ResourceLocation id, PhotoPrint.Pixels photo) {
        var manager = Minecraft.getInstance().getTextureManager();
        DynamicTexture image;
        if (manager.getTexture(id, null) instanceof DynamicTexture cached && cached.getPixels() != null) {
            image = cached;
        } else {
            image = new DynamicTexture(CameraFrame.PRINT_WIDTH, CameraFrame.PRINT_HEIGHT, false);
            manager.register(id, image);
        }
        var pixels = photo.rgb;
        int i = 0;
        for (int y = 0; y < CameraFrame.PRINT_HEIGHT; y++) {
            for (int x = 0; x < CameraFrame.PRINT_WIDTH; x++) {
                int red = pixels[i++] & 255, green = pixels[i++] & 255, blue = pixels[i++] & 255;
                image.getPixels().setPixelRGBA(x, y, 0xff000000 | blue << 16 | green << 8 | red);
            }
        }
        image.upload();
    }

    @Override
    public void render(PhotoPrint.Print print, float partial, PoseStack stack, MultiBufferSource buffers,
                       int light, int overlay) {
        if (print.pixels == null) return;
        int slot = textures.acquire(print.pixels);
        if (slot != PhotoTextureSlots.STREAM) {
            draw(print, stack, buffers, light, overlay, id(slot));
            return;
        }

        // If every slot is in use, stream only the excess pictures through a
        // separate texture. Its cutout quad writes depth and can be flushed
        // immediately, before the next upload.
        streamed = true;
        upload(STREAM, print.pixels);
        if (buffers instanceof MultiBufferSource.BufferSource source) {
            draw(print, stack, source, light, overlay, STREAM);
            source.endBatch(RenderType.entityCutoutNoCull(STREAM));
            return;
        }

        // Wrappers do not expose a flush operation. Use an independent batch
        // so the scratch texture can never be referenced by queued vertices.
        try (var scratch = new ByteBufferBuilder(256)) {
            var immediate = MultiBufferSource.immediate(scratch);
            draw(print, stack, immediate, light, overlay, STREAM);
            immediate.endBatch();
        }
    }

    private static void draw(PhotoPrint.Print print, PoseStack stack, MultiBufferSource buffers,
                             int light, int overlay, ResourceLocation id) {
        var face = print.getBlockState().getValue(PhotoPrint.FACING);
        var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(id));
        stack.pushPose();
        stack.translate(0.5, 0.5, 0.5);
        stack.mulPose(Axis.YP.rotationDegrees(-face.toYRot()));
        var pose = stack.last();
        float width = 14f / 16, height = width * CameraFrame.PRINT_HEIGHT / CameraFrame.PRINT_WIDTH;
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1 : 0;
            float v = i < 2 ? 1 : 0;
            vertices.addVertex(pose, (u - 0.5f) * width, (0.5f - v) * height, -0.436f)
                    .setColor(0xffffffff).setUv(u, v).setOverlay(overlay).setLight(light).setNormal(pose, 0, 0, 1);
        }
        stack.popPose();
    }
}
