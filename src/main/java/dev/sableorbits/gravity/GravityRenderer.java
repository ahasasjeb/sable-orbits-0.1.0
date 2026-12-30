package dev.sableorbits.gravity;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.sableorbits.SableOrbits;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** A translucent, double-sided shell that never writes depth over terrain or ships. */
@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class GravityRenderer implements BlockEntityRenderer<GravityGenerator> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(GravityDevices.GENERATOR_ENTITY.get(), context -> new GravityRenderer());
    }

    private static final int LONGITUDES = 24, LATITUDES = 12;
    private static final float[] SHELL = sphere();

    private static float[] sphere() {
        float[] points = new float[LONGITUDES * LATITUDES * 12];
        int k = 0;
        for (int y = 0; y < LATITUDES; y++) {
            for (int x = 0; x < LONGITUDES; x++) {
                for (int corner = 0; corner < 4; corner++) {
                    double lon = Math.TAU * (x + (corner == 1 || corner == 2 ? 1 : 0)) / LONGITUDES;
                    double lat = Math.PI * (y + corner / 2) / LATITUDES;
                    points[k++] = (float) (Math.sin(lat) * Math.cos(lon));
                    points[k++] = (float) Math.cos(lat);
                    points[k++] = (float) (Math.sin(lat) * Math.sin(lon));
                }
            }
        }
        return points;
    }

    @Override public int getViewDistance() { return 48; }

    @Override public boolean shouldRender(GravityGenerator generator, Vec3 camera) {
        // Sable may already have moved the camera into the ship's local coordinates.
        return generator.open() && (generator.worldCenter().closerThan(camera, getViewDistance())
                || BlockEntityRenderer.super.shouldRender(generator, camera));
    }

    @Override public AABB getRenderBoundingBox(GravityGenerator generator) {
        return new AABB(generator.getBlockPos()).inflate(generator.open() ? generator.radius : 0);
    }

    @Override
    public void render(GravityGenerator generator, float partial, PoseStack stack, MultiBufferSource buffers,
                       int light, int overlay) {
        if (!generator.open()) return;
        var vertices = buffers.getBuffer(RenderType.debugStructureQuads());
        var pose = stack.last().pose();
        int radius = generator.radius;
        for (int i = 0; i < SHELL.length; i += 3) {
            vertices.addVertex(pose, 0.5f + SHELL[i] * radius, 0.5f + SHELL[i + 1] * radius,
                    0.5f + SHELL[i + 2] * radius).setColor(79, 206, 255, 18);
        }
    }
}
