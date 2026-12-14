package dev.sableorbits;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.sableorbits.Celestial.*;
import static dev.sableorbits.SystemSnapshot.Entry;

@EventBusSubscriber(modid = SableOrbits.ID, value = Dist.CLIENT)
public final class SpaceRenderer extends DimensionSpecialEffects {
    private static final ResourceLocation SKY = texture("milky_way");
    private static final ResourceLocation BODIES = texture("surfaces");
    private static final int ROWS = Celestial.ATLAS_ROWS;
    // Front, right, back, left, north pole, south pole. Each row matches the cube-map generator.
    private static final int[][] CORNERS = {
            {6, 7, 5, 4}, {7, 3, 1, 5}, {3, 2, 0, 1}, {2, 6, 4, 0}, {2, 3, 7, 6}, {4, 5, 1, 0}
    };
    private static final Vector3f[] NORMALS = {
            new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1),
            new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, -1, 0)
    };
    private static WeakReference<ClientLevel> world = new WeakReference<>(null);
    private static final Map<UUID, Entry> previous = new HashMap<>();
    private static List<Entry> current = List.of();
    private static long received;

    private SpaceRenderer() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @SubscribeEvent
    public static void register(RegisterDimensionSpecialEffectsEvent event) {
        SystemSnapshot.clientHandler = SpaceRenderer::receive;
        event.register(SableOrbits.SPACE, new SpaceRenderer());
    }

    static void receive(SystemSnapshot packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(SableOrbits.SPACE)) return;
        previous.clear();
        if (level == world.get() && !level.tickRateManager().isFrozen()) {
            for (Entry entry : current) previous.put(entry.id(), entry);
        }
        world = new WeakReference<>(level);
        current = packet.entries();
        received = level.getGameTime();
    }

    private static ResourceLocation texture(String path) {
        return ResourceLocation.fromNamespaceAndPath(SableOrbits.ID, "textures/space/" + path + ".png");
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 color, float daylight) {
        return new Vec3(0.008, 0.012, 0.03);
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return false;
    }

    @SubscribeEvent
    public static void vacuumFog(ViewportEvent.RenderFog event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(SableOrbits.SPACE)
                || event.getType() != FogType.NONE) return;
        float far = Minecraft.getInstance().gameRenderer.getDepthFar();
        event.setNearPlaneDistance(far * 0.9f);
        event.setFarPlaneDistance(far);
        event.setCanceled(true);
    }

    @Override
    public void adjustLightmapColors(ClientLevel level, float partial, float darken, float flicker, float sky,
                                     int blockLevel, int skyLevel, Vector3f colors) {
        // No skylight in this dimension. Give vanilla material meshes a cool reflected light floor.
        float reflected = 1 - blockLevel / 15f;
        colors.add(0.43f * reflected, 0.49f * reflected, 0.56f * reflected);
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partial, Matrix4f view, Camera camera,
                             Matrix4f projection, boolean foggy, Runnable setupFog) {
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, SKY);
        BufferBuilder sky = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        cube(sky, new Matrix4f(view).scale(48), 0, 1, null);
        BufferUploader.drawWithShader(sky.buildOrThrow());
        RenderSystem.depthMask(true);
        if (level == world.get() && !current.isEmpty()) {
            RenderSystem.enableDepthTest();
            drawSystem(level, partial, view, camera);
        }
        RenderSystem.enableCull();
        setupFog.run();
        return true;
    }

    private static BufferBuilder quads(VertexFormat format) {
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, format);
    }

    private static Entry interpolate(ClientLevel level, Entry target, float partial, float alpha) {
        var container = SubLevelContainer.getContainer(level);
        if (container != null && container.getSubLevel(target.id()) instanceof ClientSubLevel body) {
            if (target.vanilla()) return null; // Sable renders the live, editable block mesh.
            if (level.tickRateManager().isFrozen()) return target;
            var pose = body.renderPose(partial);
            return new Entry(target.id(), target.type(), Celestial.center(body, pose, target.side()),
                    new Quaternionf(pose.orientation()), target.side(), 0);
        }
        Entry from = previous.get(target.id());
        if (from == null || level.tickRateManager().isFrozen()) return target;
        return new Entry(target.id(), target.type(), from.center().lerp(target.center(), alpha, new Vector3d()),
                from.rotation().slerp(target.rotation(), alpha, new Quaternionf()), target.side(), target.pieces());
    }

    private static void drawSystem(ClientLevel level, float partial, Matrix4f view, Camera camera) {
        Vec3 eye = camera.getPosition();
        float alpha = Math.clamp((level.getGameTime() - received + partial) / 4, 0, 1);
        List<Entry> bodies = new ArrayList<>(current.size());
        Vector3d sun = null;
        for (Entry target : current) {
            Entry entry = interpolate(level, target, partial, alpha);
            if (entry == null) continue;
            bodies.add(entry);
            if (entry.type() == SUN) sun = entry.center();
        }

        RenderSystem.setShaderTexture(0, BODIES);
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Entry entry : bodies) {
            if (entry.vanilla()) continue;
            Matrix4f transform = relative(view, eye, entry.center()).rotate(entry.rotation()).scale(entry.side() / 2f);
            Vector3f light = null;
            if (sun != null && entry.type() != SUN) {
                Vector3d direction = sun.sub(entry.center(), new Vector3d());
                if (direction.lengthSquared() > 0) {
                    light = entry.rotation().transformInverse(direction.normalize().get(new Vector3f()));
                }
            }
            cube(mesh, transform, entry.type().ordinal(), ROWS, light);
        }
        var surfaces = mesh.build();
        if (surfaces != null) BufferUploader.drawWithShader(surfaces);
        drawFragments(view, eye, bodies);

        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder glow = quads(DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : bodies) {
            if (entry.type() == SUN || entry.type() == EARTH) {
                Matrix4f transform = relative(view, eye, entry.center()).rotate(camera.rotation());
                halo(glow, transform, entry.type(), entry.side());
            }
        }
        var data = glow.build();
        if (data != null) BufferUploader.drawWithShader(data);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
    }

    // Beyond Sable's tracking distance use vanilla atlas sprites and the surviving pieces.
    private static void drawFragments(Matrix4f view, Vec3 eye, List<Entry> bodies) {
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        Matrix4f transform = new Matrix4f();
        for (Entry entry : bodies) {
            if (!entry.vanilla()) continue;
            Matrix4f origin = relative(view, eye, entry.center()).rotate(entry.rotation());
            var shape = Fragments.shape(entry.type(), entry.id());
            for (int i = 0; i < shape.size(); i++) {
                if ((entry.pieces() & 1L << i) == 0) continue;
                var piece = shape.get(i);
                var offset = piece.offset();
                transform.set(origin).translate(offset.getX(), offset.getY(), offset.getZ()).scale(0.5f);
                var sprite = renderer.getBlockModel(piece.block().defaultBlockState()).getParticleIcon();
                cube(mesh, transform, 0, 1, null, sprite);
            }
        }
        var data = mesh.build();
        if (data != null) BufferUploader.drawWithShader(data);
    }

    // Scale both translation and geometry to retain angular size past the far clip plane.
    private static Matrix4f relative(Matrix4f view, Vec3 eye, Vector3d center) {
        Vector3d offset = center.sub(eye.x, eye.y, eye.z, new Vector3d());
        double far = Minecraft.getInstance().gameRenderer.getDepthFar() * 0.75;
        double distance = offset.length();
        float scale = distance <= far ? 1 : (float) (far / distance);
        return new Matrix4f(view).scale(scale).translate((float) offset.x, (float) offset.y, (float) offset.z);
    }

    private static void cube(BufferBuilder mesh, Matrix4f transform, int row, int rows, Vector3f light) {
        cube(mesh, transform, row, rows, light, null);
    }

    private static void cube(BufferBuilder mesh, Matrix4f transform, int row, int rows, Vector3f light,
                             TextureAtlasSprite sprite) {
        for (int face = 0; face < 6; face++) {
            float intensity = light == null ? 1 : 0.35f + 0.65f * Math.max(0, NORMALS[face].dot(light));
            for (int i = 0; i < 4; i++) {
                int corner = CORNERS[face][i];
                int x = (corner & 1) * 2 - 1;
                int y = (corner & 2) - 1;
                int z = (corner & 4) / 2 - 1;
                float u = (face + (i == 1 || i == 2 ? 1 : 0)) / 6f;
                float v = (row + (i >= 2 ? 1 : 0)) / (float) rows;
                if (sprite != null) {
                    u = i == 1 || i == 2 ? sprite.getU1() : sprite.getU0();
                    v = i >= 2 ? sprite.getV1() : sprite.getV0();
                    intensity = face == 4 ? 0.85f : 0.6f;
                }
                mesh.addVertex(transform, x, y, z).setUv(u, v).setColor(intensity, intensity, intensity, 1);
            }
        }
    }

    private static void halo(BufferBuilder mesh, Matrix4f matrix, Celestial type, int side) {
        boolean star = type == SUN;
        int color = star ? 0xff983b : 0x60cfff;
        float half = side * 0.5f;
        for (int i = 0; i < 48; i++) {
            double a = i * Math.TAU / 48;
            double b = (i + 1) * Math.TAU / 48;
            float radius = half;
            int tint = color | (star ? 0xd0000000 : 0x90000000);
            for (int band = 1; band <= 8; band++) {
                float outer = half * (1 + band * (star ? 0.36f : 0.1f));
                int alpha = (int) ((star ? 208 : 144) * Math.pow(1 - band / 8.0, 3));
                int edge = color | alpha << 24;
                radial(mesh, matrix, a, radius, tint);
                radial(mesh, matrix, b, radius, tint);
                radial(mesh, matrix, b, outer, edge);
                radial(mesh, matrix, a, outer, edge);
                radius = outer;
                tint = edge;
            }
        }
    }

    private static void radial(BufferBuilder mesh, Matrix4f matrix, double angle, float radius, int color) {
        mesh.addVertex(matrix, (float) Math.cos(angle) * radius, (float) Math.sin(angle) * radius, 0).setColor(color);
    }
}
