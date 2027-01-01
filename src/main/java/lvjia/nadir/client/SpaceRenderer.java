package lvjia.nadir.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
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
import lvjia.nadir.universe.OrbitalSpace;
import lvjia.nadir.universe.StarCatalog;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.PlanetaryWorld;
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
    private static final ModelResourceLocation PANEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Nadir.ID, "block/solar_panel"));
    private static final int ROWS = Celestial.ATLAS_ROWS;
    private static final double FRAGMENT_DETAIL_RANGE = 96;
    // Front, right, back, left, north pole, south pole. Each row matches the cube-map generator.
    static final int[][] CORNERS = {
            {6, 7, 5, 4}, {7, 3, 1, 5}, {3, 2, 0, 1}, {2, 6, 4, 0}, {2, 3, 7, 6}, {4, 5, 1, 0}
    };
    static final Vector3f[] NORMALS = {
            new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, 0, -1),
            new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, -1, 0)
    };
    private static WeakReference<ClientLevel> world = new WeakReference<>(null);
    private static final Map<UUID, Entry> previous = new HashMap<>();
    private static final PlanetSky SURFACE = new PlanetSky();
    private static VertexBuffer stars;
    private static final List<AtmosphereRenderer> nearbyAir = new ArrayList<>();
    private static SkyProjection terrainLens;
    private static Vector3d terrainSun;
    private static List<Entry> current = List.of();
    private static Entry sunTarget;
    private static double yOffset;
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
        event.register(PlanetaryWorld.SURFACE, SURFACE);
    }

    @SubscribeEvent
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        event.register(PANEL);
    }

    static void receive(SystemSnapshot packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !Nadir.isSpace(level)) return;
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
        yOffset = packet.yOffset();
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
        Vector3d center = localPosition(entry.center());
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
        if (stars != null) {
            stars.close();
            stars = null;
        }
        world.clear();
        nearbyAir.clear();
        SURFACE.clear();
        sunTarget = null;
        yOffset = 0;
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
    public static void prepareCamera(ViewportEvent.ComputeCameraAngles event) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level != null && level.effects() == SURFACE && event.getCamera() == client.gameRenderer.getMainCamera()) {
            SURFACE.prepare(level, event);
        }
    }

    private static Vector3d localPosition(Vector3d global) {
        return new Vector3d(global.x, global.y - yOffset, global.z);
    }

    static Vec3 orbitalEye(ClientLevel level, Vec3 pos) {
        return new Vec3(pos.x, pos.y + yOffset, pos.z);
    }

    @SubscribeEvent
    public static void vacuumFog(ViewportEvent.RenderFog event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !Nadir.isSpace(level) || event.getType() != FogType.NONE) return;
        float far = Minecraft.getInstance().gameRenderer.getDepthFar();
        if (level.effects() == SURFACE) {
            if (!SURFACE.active()) return;
            SURFACE.fog(event, far);
        } else {
            event.setNearPlaneDistance(far * 0.9f);
            event.setFarPlaneDistance(far);
        }
        event.setCanceled(true);
    }

    @Override
    public void adjustLightmapColors(ClientLevel level, float partial, float darken, float flicker, float sky,
                                     int blockLevel, int skyLevel, Vector3f colors) {
        // No skylight in this dimension. Give vanilla material meshes a cool reflected light floor.
        float reflected = 1 - blockLevel / 15f;
        colors.add(0.43f * reflected, 0.49f * reflected, 0.56f * reflected);
    }

    // A pure orbital dimension has no local precipitation (even if the Overworld's
    // command clock is wet). Only planetary terrain supplies surface weather.
    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partial, LightTexture light, double x, double y, double z) {
        return true;
    }

    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) { return true; }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partial, Matrix4f view, Camera camera,
                             Matrix4f projection, boolean foggy, Runnable setupFog) {
        Vec3 eye = orbitalEye(level, camera.getPosition());
        drawSky(level, view, projection, eye, camera.rotation(), frame(level, partial, true), 1, 1, partial);
        setupFog.run();
        return true;
    }

    static void drawSky(ClientLevel level, Matrix4f view, Matrix4f projection, Vec3 eye, Quaternionf billboard,
                        List<Entry> bodies, float visibility, float starlight, float partial) {
        nearbyAir.clear();
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        boolean planetary = level.effects() == SURFACE;
        float galaxy = planetary && SURFACE.active() ? SURFACE.galaxyVisibility() : 1;
        if (galaxy > 0 || starlight > 0) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
        if (galaxy > 0) {
            RenderSystem.setShaderColor(1, 1, 1, galaxy);
            RenderSystem.setShaderTexture(0, SKY);
            BufferBuilder sky = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
            cube(sky, new Matrix4f(view).scale(48), 0, 1, null);
            BufferUploader.drawWithShader(sky.buildOrThrow());
        }
        if (starlight > 0) {
            if (stars == null) stars = buildStars();
            RenderSystem.setShaderColor(1, 1, 1, starlight);
            stars.bind();
            stars.drawWithShader(view, projection, GameRenderer.getPositionColorShader());
            VertexBuffer.unbind();
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        if (!bodies.isEmpty()) {
            RenderSystem.enableDepthTest();
            float daylight = planetary ? SURFACE.daylight() * SURFACE.opacity() : 0;
            if (planetary) {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1, 1, 1, visibility);
            }
            Minecraft client = Minecraft.getInstance();
            var lens = new SkyProjection(view, projection, eye, billboard,
                    client.getMainRenderTarget().height, client.gameRenderer.getDepthFar());
            double tick = level.getGameTime() + (level.tickRateManager().isFrozen() ? 0.0 : (double) partial);
            drawSystem(lens, bodies, daylight, tick);
            // Sky depths only order the orbital models against one another.
            // A compressed Sun must never clip geometry on a nearby plot.
            RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
        RenderSystem.enableCull();
    }

    @SubscribeEvent
    public static void drawLocalWeather(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || nearbyAir.isEmpty()) return;
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        AtmosphereRenderer.draw(nearbyAir, terrainLens, terrainSun, true);
        nearbyAir.clear();
        RenderSystem.enableCull();
    }

    private static BufferBuilder quads(VertexFormat format) {
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, format);
    }

    // One static, camera-centred mesh. Only its view matrix changes during flight.
    private static VertexBuffer buildStars() {
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_COLOR);
        var ray = new Vector3f();
        var right = new Vector3f();
        var up = new Vector3f();
        for (var star : StarCatalog.STARS) {
            ray.set((float) star.x(), (float) star.y(), (float) star.z());
            right.set(-ray.z, 0, ray.x).normalize();
            ray.cross(right, up);
            float radius = 0.043f + 0.013f * Math.max(0, 4.5f - (float) star.magnitude());
            ray.mul(48);
            right.mul(radius);
            up.mul(radius);
            int color = Math.min(255, star.red()) << 16
                    | Math.min(255, star.green()) << 8 | Math.min(255, star.blue());
            if (star.magnitude() <= 3.6) {
                starQuad(mesh, ray, right, up, 3, color | 0x0c000000);
                starQuad(mesh, ray, right, up, 1.8f, color | 0x19000000);
            }
            starQuad(mesh, ray, right, up, 1, color | 0xff000000);
        }
        var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh.buildOrThrow());
        VertexBuffer.unbind();
        return buffer;
    }

    private static void starQuad(BufferBuilder mesh, Vector3f center, Vector3f right, Vector3f up,
                                 float size, int color) {
        for (int corner = 0; corner < 4; corner++) {
            float x = corner == 0 || corner == 3 ? -size : size;
            float y = corner < 2 ? -size : size;
            mesh.addVertex(center.x + x * right.x + y * up.x, center.y + y * up.y,
                    center.z + x * right.z + y * up.z).setColor(color);
        }
    }

    private static Entry interpolate(ClientLevel level, Entry target, float alpha, boolean orbit) {
        Entry from = previous.get(target.id());
        if (level.tickRateManager().isFrozen()) return target;
        if (from == null) from = target;
        // A four-tick interpolation delay can put a fast planet ahead of the
        // camera during ascent. Match the observer's translating frame in orbit.
        Vector3d center = orbit && !target.type().fragment()
                ? new Vector3d(target.center()).fma(alpha * 0.2, target.velocity())
                : from.center().lerp(target.center(), alpha, new Vector3d());
        return new Entry(target.id(), target.type(), center, from.rotation().slerp(target.rotation(), alpha, new Quaternionf()),
                target.pieces(), target.side(), target.jets(), target.panels(), target.mass(), target.velocity());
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
            if (target.type() == SATELLITE
                    && container.getSubLevel(target.id()) instanceof ClientSubLevel craft)
                drawPanels(event, client, level, craft, target);
        }
    }

    private static void drawPanels(RenderLevelStageEvent event, Minecraft client, ClientLevel level,
                                   ClientSubLevel craft, Entry satelliteTarget) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var pose = craft.renderPose(partial);
        Vector3d core = Celestial.center(craft, pose);
        if (!event.getFrustum().isVisible(new AABB(core.x - 2, core.y - 2, core.z - 2,
                core.x + 2, core.y + 2, core.z + 2))) return;
        float alpha = Math.clamp((level.getGameTime() - received + partial) / 4, 0, 1);
        Vector3d sun = localPosition(interpolate(level, sunTarget, alpha, true).center());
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

    static List<Entry> frame(ClientLevel level, float partial, boolean orbit) {
        if (level != world.get() || current.isEmpty()) return List.of();
        float alpha = Math.clamp((level.getGameTime() - received + partial) / 4, 0, 1);
        List<Entry> bodies = new ArrayList<>(current.size());
        var container = orbit ? SubLevelContainer.getContainer(level) : null;
        for (Entry target : current) {
            if (container != null && container.getSubLevel(target.id()) instanceof ClientSubLevel body) {
                if (target.vanilla() && !target.type().namedAsteroid()) continue;
                if (target.mass() > 0) {
                    // Clouds must rotate with the live terrain, including after a clock jump.
                    var pose = body.renderPose(partial);
                    Vector3d center = Celestial.center(body, pose);
                    center.y += OrbitalSpace.BAND * Math.rint((target.center().y - center.y) / OrbitalSpace.BAND);
                    bodies.add(new Entry(target.id(), target.type(), center, new Quaternionf(pose.orientation()),
                            0, target.side(), 0, null, target.mass(), target.velocity()));
                    continue;
                }
            }
            bodies.add(interpolate(level, target, alpha, orbit));
        }
        return bodies;
    }

    private static void drawSystem(SkyProjection lens, List<Entry> bodies, float daylight, double tick) {
        Vector3d sun = null;
        for (Entry entry : bodies) if (entry.type() == SUN) sun = entry.center();

        // Very close to the photosphere a whole Sun scaled below the far
        // plane can put the visible face inside vanilla's 5 cm near clip.
        Matrix4f saved = RenderSystem.getProjectionMatrix();
        boolean nearSun = sun != null && lens.far < 400
                && sun.distance(lens.eye.x, lens.eye.y, lens.eye.z) < SUN.side;
        if (nearSun) {
            float ratio = 1f / 8;
            Matrix4f closer = new Matrix4f(saved).m22(-1 + (saved.m22() + 1) * ratio).m32(saved.m32() * ratio);
            RenderSystem.setProjectionMatrix(closer, RenderSystem.getVertexSorting());
        }
        var distantAir = new ArrayList<AtmosphereRenderer>();
        drawDistantBodies(lens, bodies, sun, tick, distantAir);
        drawFragments(lens, bodies, sun, daylight);
        AtmosphereRenderer.draw(distantAir, lens, sun, false);
        terrainLens = lens;
        terrainSun = sun;

        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        if (Minecraft.getInstance().getDebugOverlay().showDebugScreen()) {
            drawPredictions(lens);
        } else if (nextRequest != 0 || lastFrame != null) {
            clearPredictions();
        }
        BufferBuilder glow = quads(DefaultVertexFormat.POSITION_COLOR);
        for (Entry entry : bodies) {
            Celestial type = entry.type();
            if (type.fragment()) continue;
            double distance = lens.distance(entry);
            double radius = SkyProjection.extent(entry, distance);
            boolean unresolved = type == SATELLITE ? distance > FRAGMENT_DETAIL_RANGE : lens.unresolved(entry, distance);
            if (unresolved) {
                if (sun != null) point(glow, lens, entry, distance, sun, daylight);
            }
            if (type == SUN && distance > entry.side() * .9 && lens.visible(entry, distance, radius * 3)) {
                Matrix4f transform = lens.relative(entry, distance, radius).rotate(lens.billboard);
                // The photosphere shrinks below a pixel in the outer system.
                // Keep its glare recognisable even at low screen resolutions.
                double diameter = Math.max(SkyProjection.width(entry, distance), 2 * distance / lens.focalPixels);
                halo(glow, transform, type, diameter, daylight);
            }
        }
        var data = glow.build();
        if (data != null) BufferUploader.drawWithShader(data);
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        if (nearSun) RenderSystem.setProjectionMatrix(saved, RenderSystem.getVertexSorting());
    }

    private static boolean trackedPlanet(Entry entry) {
        if (entry.mass() <= 0) return false;
        var level = world.get();
        var container = level == null ? null : SubLevelContainer.getContainer(level);
        return container != null && container.getSubLevel(entry.id()) instanceof ClientSubLevel;
    }

    private static void drawDistantBodies(SkyProjection lens, List<Entry> bodies, Vector3d sun,
                                          double tick, List<AtmosphereRenderer> distantAir) {
        RenderSystem.setShaderTexture(0, BODIES);
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        for (Entry entry : bodies) {
            if (entry.vanilla()) continue;
            double distance = lens.distance(entry);
            double radius = SkyProjection.extent(entry, distance);
            if (lens.unresolved(entry, distance)) continue;
            double haze = Atmosphere.hazeHeight(entry.type(), entry.mass() > 0);
            if (!lens.visible(entry, distance, radius + 1.74 * haze)) continue;
            boolean tracked = distance - radius < lens.far && trackedPlanet(entry);
            if (haze > 0 && sun != null) {
                var sky = new AtmosphereRenderer(lens, entry, distance, sun, tick, tracked);
                (tracked ? nearbyAir : distantAir).add(sky);
            }
            if (tracked || Atmosphere.giant(entry.type())) continue;
            float half = (float) (SkyProjection.width(entry, distance) * .5);
            Matrix4f transform = lens.relative(entry, distance, radius).rotate(entry.rotation()).scale(half);
            Vector3f light = null;
            if (sun != null && entry.type() != SUN) {
                Vector3d direction = sun.sub(entry.center(), new Vector3d());
                if (direction.lengthSquared() > 0) {
                    light = entry.rotation().transformInverse(direction.normalize().get(new Vector3f()));
                }
            }
            cube(mesh, transform, entry.type().textureIndex(), ROWS, light);
        }
        var surfaces = mesh.build();
        if (surfaces != null) BufferUploader.drawWithShader(surfaces);
    }

    private static void point(BufferBuilder mesh, SkyProjection lens, Entry body, double distance,
                              Vector3d sun, float daylight) {
        if (distance <= 0 || !lens.visible(body, distance, 0)) return;
        float alpha;
        int rgb;
        if (body.type() == SATELLITE) {
            if ((body.pieces() & 1) == 0) return;
            // The three interactive blocks would span thousands of kilometres
            // if used literally in the surface sky. Show the moving glint instead.
            alpha = (float) Math.min(1, 40 / distance) * (1 - 0.45f * daylight);
            rgb = 0xc2ecff;
        } else {
            Vector3d light = sun.sub(body.center(), new Vector3d());
            double lightDistance = light.length();
            double cosine = lightDistance == 0 ? 1 : light.dot(lens.eye.x - body.center().x,
                    lens.eye.y - body.center().y, lens.eye.z - body.center().z) / (lightDistance * distance);
            double magnitude = SkyProjection.magnitude(body.type(), lightDistance, distance, cosine);
            alpha = (float) Math.clamp((7 - magnitude) / 8, 0, 1);
            if (body.type() != SUN) alpha *= 1 - (body.type() == MOON ? .55f : .8f) * daylight;
            rgb = orbitColor(body.type());
        }
        if (alpha < 0.04f) return;
        int color = rgb | ((int) (alpha * 255) << 24);
        Matrix4f at = lens.relative(body, distance, 0).rotate(lens.billboard);
        float r = (float) ((0.55 + 0.6 * alpha) * distance / lens.focalPixels);
        mesh.addVertex(at, -r, -r, 0).setColor(color);
        mesh.addVertex(at, r, -r, 0).setColor(color);
        mesh.addVertex(at, r, r, 0).setColor(color);
        mesh.addVertex(at, -r, r, 0).setColor(color);
    }

    private static void drawPredictions(SkyProjection lens) {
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
        Vec3 eye = lens.eye;
        Vector3d offset = new Vector3d();
        Vector3f from = new Vector3f();
        for (var path : paths) {
            Celestial type = path.type();
            var points = path.points();
            double distance = points.getFirst().distance(eye.x, eye.y, eye.z);
            boolean fragment = type != null && type.fragment();
            if (fragment && distance > 1200) continue;
            if (type != null && type.primary != null && distance > lens.focalPixels * type.semiMajorAxisKm() * 0.002) continue;
            int rgb = orbitColor(type);
            int opacity = fragment ? 115 : 235;
            int previousColor = 0;
            for (int i = 0; i < points.size(); i++) {
                offset.set(points.get(i)).sub(eye.x, eye.y, eye.z);
                double length = offset.length();
                offset.mul(lens.scale(length, 0));
                int alpha = (int) (opacity * (1.0 - 0.8 * i / (points.size() - 1)));
                int color = rgb | (alpha << 24);
                if (i > 0) {
                    lines.addVertex(lens.view, from.x, from.y, from.z).setColor(previousColor);
                    lines.addVertex(lens.view, (float) offset.x, (float) offset.y, (float) offset.z).setColor(color);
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
            case NEPTUNE -> 0x709dff;
            case ICE, MOON, PHOBOS, DEIMOS, IO, EUROPA, GANYMEDE, CALLISTO, ENCELADUS, DIMORPHOS,
                    TITAN, TITANIA, OBERON, TRITON, CHARON -> 0xc4eaff;
            case ASTEROID, TROJAN, KUIPER, DIDYMOS, EROS, VESTA, BENNU -> 0xe6bf96;
            case ARROKOTH -> 0xff916b;
            default -> 0xcebaff;
        };
    }

    // Beyond Sable's tracking distance use vanilla atlas sprites and the surviving pieces.
    private static void drawFragments(SkyProjection lens, List<Entry> bodies,
                                      Vector3d sun, float daylight) {
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
        BufferBuilder mesh = quads(DefaultVertexFormat.POSITION_TEX_COLOR);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        Matrix4f transform = new Matrix4f();
        for (Entry entry : bodies) {
            long pieces = entry.pieces();
            if (!entry.vanilla() || pieces == 0) continue;
            if (daylight == 1 && entry.type().fragment()) continue;
            double distance = lens.distance(entry);
            boolean named = entry.type().namedAsteroid();
            if (entry.type() == SATELLITE && distance > FRAGMENT_DETAIL_RANGE) continue;
            if (named && lens.unresolved(entry, distance)) continue;
            double radius = named ? SkyProjection.extent(entry, distance) : 12;
            if (!lens.visible(entry, distance, radius)) continue;
            Matrix4f origin = lens.relative(entry, distance, radius).rotate(entry.rotation());
            var shape = Fragments.shape(entry.type(), entry.id());
            if (named) {
                origin.scale((float) Fragments.modelScale(entry.type(), shape));
            } else if (distance > FRAGMENT_DETAIL_RANGE) {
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
                            .scale(14f / 16, 2f / 16, 14f / 16);
                }
                transform.scale(0.5f);
                var sprite = renderer.getBlockModel(piece.block().defaultBlockState()).getParticleIcon();
                cube(mesh, transform, 0, 1, null, sprite);
            }
        }
        var data = mesh.build();
        if (data != null) BufferUploader.drawWithShader(data);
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

    private static void halo(BufferBuilder mesh, Matrix4f matrix, Celestial type, double side, float daylight) {
        boolean star = type == SUN;
        float half = (float) (side * 0.5);
        // Forward scattering widens the glow in a bright atmosphere while
        // preserving the angular width and depth of the actual photosphere.
        float spread = star ? .36f + daylight : .1f;
        for (int i = 0; i < Halo.SEGMENTS; i++) {
            float radius = half;
            int tint = Halo.tint(star, 0);
            for (int band = 1; band <= Halo.BANDS; band++) {
                float outer = half * (1 + band * spread);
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
