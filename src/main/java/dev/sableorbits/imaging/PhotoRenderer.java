package dev.sableorbits.imaging;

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

import java.util.LinkedHashMap;

@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class PhotoRenderer implements BlockEntityRenderer<PhotoPrint.Print> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PhotoPrint.ENTITY.get(), context -> new PhotoRenderer());
    }

    // RenderType memoizes texture names. Recycle the same 64 slots as well as the
    // backing textures, even when a gallery is repeatedly unloaded and revisited.
    private static final int CAPACITY = 64;
    private static final LinkedHashMap<PhotoPrint.Pixels, ResourceLocation> textures =
            new LinkedHashMap<>(CAPACITY, 0.75f, true);

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        var manager = Minecraft.getInstance().getTextureManager();
        textures.values().forEach(manager::release);
        textures.clear();
    }

    private static ResourceLocation texture(PhotoPrint.Pixels photo) {
        var existing = textures.get(photo);
        if (existing != null) return existing;
        var manager = Minecraft.getInstance().getTextureManager();
        var id = textures.size() < CAPACITY
                ? ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "dynamic/photo/" + textures.size())
                : textures.pollFirstEntry().getValue();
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
        textures.put(photo, id);
        return id;
    }

    @Override
    public void render(PhotoPrint.Print print, float partial, PoseStack stack, MultiBufferSource buffers,
                       int light, int overlay) {
        if (print.pixels == null) return;
        var face = print.getBlockState().getValue(PhotoPrint.FACING);
        var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(texture(print.pixels)));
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
