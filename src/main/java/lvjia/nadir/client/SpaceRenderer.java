package lvjia.nadir.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.Nadir;
import lvjia.nadir.network.OrbitFrame;
import lvjia.nadir.network.SystemSnapshot;
import lvjia.nadir.satellite.SatelliteSounds;
import lvjia.nadir.satellite.SolarTracking;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.Fragments;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.FrustumIntersection;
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
import java.util.concurrent.CompletableFuture;

import static lvjia.nadir.network.SystemSnapshot.Entry;
import static lvjia.nadir.universe.Celestial.*;

@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
public final class SpaceRenderer extends DimensionSpecialEffects {
    private static final ResourceLocation SKY = texture("milky_way");
    private static final ResourceLocation BODIES = texture("surfaces");
    private static final ResourceLocation WATER_TEXTURE = ResourceLocation.withDefaultNamespace("block/water_still");
    private static final ModelResourceLocation PANEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Nadir.ID, "block/solar_panel"));
    private static final int ROWS = Celestial.ATLAS_ROWS;
    private static final double FRAGMENT_DETAIL_RANGE_SQUARED = 96 * 96;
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
    private static Entry sunTarget;
    private static long received;
    private static long nextJetSound;
    private static long nextRequest;
    private static OrbitFrame lastFrame;
    private static CompletableFuture<List<OrbitPrediction.Path>> prediction;
    private static List<OrbitPrediction.Path> paths = List.of();

    private SpaceRenderer() {
        super(Float.NaN, false, SkyType.NONE, false, false);
    }

    @SubscribeEvent
    public static void register(RegisterDimensionSpecialEffectsEvent event) {
        SystemSnapshot.clientHandler = SpaceRenderer::receive;
        OrbitFrame.clientHandler = SpaceRenderer::predict;
        event.register(Nadir.SPACE, new SpaceRenderer());
    }

    @SubscribeEvent
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(PANEL);
    }

    static void receive(SystemSnapshot packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(Nadir.SPACE)) return;
        if (level != world.get()) {
            clearPredictions();
            nextJetSound = 0;
        }
        previous.clear();
        if (level == world.get() && !level.tickRateManager().isFrozen()) {
            for (Entry entry : current) previous.put(entry.id(), entry);
        }
        world = new WeakReference<>(level);
        current = packet.entries();
        received = level.getGameTime();
        sunTarget = null;
        for (Entry entry : current) {
            if (entry.type() == SUN) sunTarget = entry;
            if (entry.type() == SATELLITE) {
                if (!level.tickRateManager().isFrozen()) exhaust(level, entry);
            }
        }
    }

    // Emit locally at the snapshot cadence instead of sending individual particle packets.
    private static void exhaust(ClientLevel level, Entry entry) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var center = entry.center();
        if ((entry.pieces() & 1) == 0 || center.distanceSquared(camera.x, camera.y, camera.z) > 48 * 48) return;
        // One spatial hiss for a group of jets, with a cooldown even during long burns.
        if (entry.jets() != 0 && received >= nextJetSound && center.distanceSquared(camera.x, camera.y, camera.z) < 256) {
            level.playLocalSound(center.x, center.y, center.z, SatelliteSounds.JET.get(), SoundSource.BLOCKS,
                    0.18f, 0.94f + level.random.nextFloat() * 0.12f, false);
            nextJetSound = received + 48 + level.random.nextInt(32);
        }
        for (Direction face : Direction.values()) {
            if ((entry.jets() & 1 << face.ordinal()) == 0) continue;
            float y = face.getAxis() == Direction.Axis.X ? 3 / 16f : 0;
            var axis = new Vector3f(face.getStepX(), face.getStepY(), face.getStepZ());
            var offset = new Vector3f(0, y, 0).fma(0.53f, axis);
            entry.rotation().transform(offset);
            entry.rotation().transform(axis).mul(0.14f);
            level.addParticle(ParticleTypes.SOUL_FIRE_FLAME,
                    center.x + offset.x, center.y + offset.y, center.z + offset.z, axis.x, axis.y, axis.z);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() != world.get()) return;
        world.clear();
        sunTarget = null;
        current = List.of();
        previous.clear();
        clearPredictions();
    }

    private static void clearPredictions() {
        nextRequest = 0;
        lastFrame = null;
        prediction = null;
        paths = List.of();
    }

    private static void predict(OrbitFrame frame) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.level != world.get() || !client.getDebugOverlay().showDebugScreen()) return;
        if (frame.equals(lastFrame)) return;
        lastFrame = frame;
        prediction = CompletableFuture.supplyAsync(() -> OrbitPrediction.calculate(frame), Util.backgroundExecutor());
    }

    private static ResourceLocation texture(String path) {
        return ResourceLocation.fromNamespaceAndPath(Nadir.ID, "textures/space/" + path + ".png");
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
        if (level == null || !level.dimension().location().equals(Nadir.SPACE)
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
            drawSystem(level, partial, view, camera, projection);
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
            if (target.vanilla() || target.type() == WATER) return null; // Sable renders the live, editable block mesh.
            if (level.tickRateManager().isFrozen()) return target;
            var pose = body.renderPose(partial);
            return new Entry(target.id(), target.type(), Celestial.center(body, pose, target.side()),
                    new Quaternionf(pose.orientation()), 0, target.side());
        }
        Entry from = previous.get(target.id());
        if (from == null || level.tickRateManager().isFrozen()) return target;
        return new Entry(target.id(), target.type(), from.center().lerp(target.center(), alpha, new Vector3d()),
                from.rotation().slerp(target.rotation(), alpha, new Quaternionf()), target.pieces(), target.side(),
                target.jets(), target.panels());
    }

    // Sable draws the fixed mounts and any player construction. Only the two cell
    // arrays move, using the same interpolated plot pose as the rest of the build.
    @SubscribeEvent
    public static void drawPanels(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null || level != world.get() || sunTarget == null) return;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        for (Entry target : current) {
            if (target.type() == SATELLITE && container.getSubLevel(target.id()) instanceof ClientSubLevel craft)
                drawPanels(event, client, level, craft, target);
        }
    }

    private static void drawPanels(RenderLevelStageEvent event, Minecraft client, ClientLevel level,
                                   ClientSubLevel craft, Entry satelliteTarget) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var pose = craft.renderPose(partial);
        Vector3d core = Celestial.center(craft, pose, 1);
        if (!event.getFrustum().isVisible(new AABB(core.x - 2, core.y - 2, core.z - 2,
                core.x + 2, core.y + 2, core.z + 2))) return;
        float alpha = Math.clamp((level.getGameTime() - received + partial) / 4, 0, 1);
        Vector3d sun = interpolate(level, sunTarget, partial, alpha).center();
        Quaternionf rotation = new Quaternionf(pose.orientation());
        Vec3 eye = event.getCamera().getPosition();
        var stack = event.getPoseStack();
        var buffers = client.renderBuffers().bufferSource();
        var layer = RenderType.entitySolid(TextureAtlas.LOCATION_BLOCKS);
        var model = client.getModelManager().getModel(PANEL);
        var renderer = client.getBlockRenderer().getModelRenderer();
        var parts = Fragments.shape(SATELLITE, satelliteTarget.id());
        stack.pushPose();
        stack.translate(core.x - eye.x, core.y - eye.y, core.z - eye.z);
        stack.mulPose(rotation);
        for (int i = 1; i < parts.size(); i++) {
            if ((satelliteTarget.pieces() & 1L << i) == 0) continue;
            int wing = parts.get(i).offset().getX();
            stack.pushPose();
            stack.translate(wing, SolarTracking.OFFSET, 0);
            stack.mulPose(satelliteTarget.panels() == null ? SolarTracking.orientation(sun, core, rotation, wing)
                    : satelliteTarget.panelRotation(sun, wing));
            stack.translate(-0.5f, -SolarTracking.HEIGHT, -0.5f);
            renderer.renderModel(stack.last(), buffers.getBuffer(layer), Nadir.PANEL.get().defaultBlockState(),
                    model, 1, 1, 1, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            stack.popPose();
        }
        stack.popPose();
        buffers.endBatch(layer);
    }

    private static void drawSystem(ClientLevel level, float partial, Matrix4f view, Camera camera, Matrix4f projection) {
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
            if (entry.vanilla() || entry.type() == WATER) continue;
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
        drawFragments(view, eye, projection, bodies, sun);

        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        if (Minecraft.getInstance().getDebugOverlay().showDebugScreen()) {
            drawPredictions(view, eye);
        } else if (nextRequest != 0 || lastFrame != null) {
            clearPredictions();
        }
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

    private static void drawPredictions(Matrix4f view, Vec3 eye) {
        if (prediction != null && prediction.isDone()) {
            paths = prediction.join();
            prediction = null;
        }
        long now = Util.getMillis();
        if (prediction == null && now >= nextRequest) {
            PacketDistributor.sendToServer(OrbitFrame.Request.INSTANCE);
            // Commands can still alter velocity while frozen. Identical frames
            // reuse the cached paths without starting another integration.
            nextRequest = now + 1000;
        }
        if (paths.isEmpty()) return;

        BufferBuilder lines = Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
        double far = Minecraft.getInstance().gameRenderer.getDepthFar() * 0.75;
        Vector3d offset = new Vector3d();
        Vector3f from = new Vector3f();
        for (var path : paths) {
            Celestial type = path.type();
            var points = path.points();
            double distance = points.getFirst().distance(eye.x, eye.y, eye.z);
            boolean fragment = type != null && type.fragment();
            if (fragment && distance > 1200) continue;
            if (type != null && type.primary != null && distance > 2400) continue;
            int rgb = orbitColor(type);
            int opacity = fragment ? 115 : 235;
            int previousColor = 0;
            for (int i = 0; i < points.size(); i++) {
                offset.set(points.get(i)).sub(eye.x, eye.y, eye.z);
                double length = offset.length();
                if (length > far) offset.mul(far / length);
                int alpha = (int) (opacity * (1.0 - (double) i / (points.size() - 1)));
                int color = rgb | (alpha << 24);
                if (i > 0) {
                    lines.addVertex(view, from.x, from.y, from.z).setColor(previousColor);
                    lines.addVertex(view, (float) offset.x, (float) offset.y, (float) offset.z).setColor(color);
                }
                offset.get(from);
                previousColor = color;
            }
        }
        var data = lines.build();
        if (data != null) BufferUploader.drawWithShader(data);
    }

    private static int orbitColor(Celestial type) {
        return switch (type) {
            case null -> 0x69ff95;
            case SUN, VENUS, SATURN -> 0xffdc78;
            case EARTH -> 0x4ddaff;
            case MARS -> 0xff7554;
            case JUPITER -> 0xffad65;
            case URANUS -> 0x69ffdc;
            case WATER, NEPTUNE -> 0x709dff;
            case ICE, MOON, PHOBOS, DEIMOS, IO, EUROPA, GANYMEDE, CALLISTO, ENCELADUS, DIMORPHOS,
                    TITAN, TITANIA, OBERON, TRITON, CHARON -> 0xc4eaff;
            case ASTEROID, TROJAN, KUIPER, DIDYMOS, EROS, VESTA, BENNU -> 0xe6bf96;
            case ARROKOTH -> 0xff916b;
            default -> 0xcebaff;
        };
    }

    // Beyond Sable's tracking distance use vanilla atlas sprites and the surviving pieces.
    private static void drawFragments(Matrix4f view, Vec3 eye, Matrix4f projection, List<Entry> bodies, Vector3d sun) {
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        Matrix4f transform = new Matrix4f();
        Matrix4f origin = new Matrix4f();
        FrustumIntersection frustum = new FrustumIntersection(new Matrix4f(projection).mul(view));
        double far = Minecraft.getInstance().gameRenderer.getDepthFar() * 0.75;
        for (Entry entry : bodies) {
            if (entry.type() == WATER) {
                var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(WATER_TEXTURE);
                transform.set(relative(view, eye, entry.center())).rotate(entry.rotation()).scale(entry.side() / 2f);
                cube(mesh, transform, 0, 1, null, sprite);
                continue;
            }
            long pieces = entry.pieces();
            if (!entry.vanilla() || pieces == 0) continue;
            double x = entry.center().x - eye.x;
            double y = entry.center().y - eye.y;
            double z = entry.center().z - eye.z;
            double distanceSquared = x * x + y * y + z * z;
            float scale = (float) Math.min(1, far / Math.sqrt(distanceSquared));
            if (!frustum.testSphere((float) (scale * x), (float) (scale * y), (float) (scale * z), 12 * scale)) continue;
            origin.set(view).scale(scale).translate((float) x, (float) y, (float) z).rotate(entry.rotation());
            var shape = Fragments.shape(entry.type(), entry.id());
            if (entry.type() != SATELLITE && distanceSquared > FRAGMENT_DETAIL_RANGE_SQUARED) {
                var block = shape.get(Long.numberOfTrailingZeros(pieces)).block();
                var sprite = renderer.getBlockModel(block.defaultBlockState()).getParticleIcon();
                transform.set(origin).scale((float) Math.cbrt(Long.bitCount(pieces)) * 0.5f);
                cube(mesh, transform, 0, 1, null, sprite);
                continue;
            }
            for (; pieces != 0; pieces &= pieces - 1) {
                int i = Long.numberOfTrailingZeros(pieces);
                var piece = shape.get(i);
                var offset = piece.offset();
                transform.set(origin).translate(offset.getX(), offset.getY(), offset.getZ());
                if (piece.block() == Nadir.PANEL.get()) {
                    transform.translate(0, SolarTracking.OFFSET, 0)
                            .rotate(entry.panelRotation(sun, offset.getX()))
                            .scale(1, 0.12f, 0.875f);
                }
                transform.scale(0.5f);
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
        boolean water = sprite != null && WATER_TEXTURE.equals(sprite.contents().name());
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
                float red = water ? intensity * 0.25f : intensity;
                float green = water ? intensity * 0.46f : intensity;
                mesh.addVertex(transform, x, y, z).setUv(u, v).setColor(red, green, intensity, 1);
            }
        }
    }

    // There are only two fixed halo gradients and 49 distinct ring endpoints.
    // Keep the final endpoint at TAU (not zero), and the original float radius
    // multiplication order, to preserve exactly the same vertex coordinates.
    static final class Halo {
        static final int SEGMENTS = 48;
        static final int BANDS = 8;
        private static final float[] X = new float[SEGMENTS + 1];
        private static final float[] Y = new float[SEGMENTS + 1];
        private static final int[][] COLORS = new int[2][BANDS + 1];

        static {
            for (int i = 0; i <= SEGMENTS; i++) {
                double angle = i * Math.TAU / SEGMENTS;
                X[i] = (float) Math.cos(angle);
                Y[i] = (float) Math.sin(angle);
            }
            for (int type = 0; type < COLORS.length; type++) {
                boolean star = type == 1;
                int color = star ? 0xff983b : 0x60cfff;
                COLORS[type][0] = color | (star ? 0xd0000000 : 0x90000000);
                for (int band = 1; band <= BANDS; band++) {
                    int alpha = (int) ((star ? 208 : 144) * Math.pow(1 - band / 8.0, 3));
                    COLORS[type][band] = color | alpha << 24;
                }
            }
        }

        static float x(int segment, float radius) { return X[segment] * radius; }
        static float y(int segment, float radius) { return Y[segment] * radius; }
        static int tint(boolean star, int band) { return COLORS[star ? 1 : 0][band]; }
    }

    private static void halo(BufferBuilder mesh, Matrix4f matrix, Celestial type, int side) {
        boolean star = type == SUN;
        float half = side * 0.5f;
        for (int i = 0; i < Halo.SEGMENTS; i++) {
            float radius = half;
            int tint = Halo.tint(star, 0);
            for (int band = 1; band <= Halo.BANDS; band++) {
                float outer = half * (1 + band * (star ? 0.36f : 0.1f));
                int edge = Halo.tint(star, band);
                radial(mesh, matrix, i, radius, tint);
                radial(mesh, matrix, i + 1, radius, tint);
                radial(mesh, matrix, i + 1, outer, edge);
                radial(mesh, matrix, i, outer, edge);
                radius = outer;
                tint = edge;
            }
        }
    }

    private static void radial(BufferBuilder mesh, Matrix4f matrix, int segment, float radius, int color) {
        mesh.addVertex(matrix, Halo.x(segment, radius), Halo.y(segment, radius), 0).setColor(color);
    }
}
