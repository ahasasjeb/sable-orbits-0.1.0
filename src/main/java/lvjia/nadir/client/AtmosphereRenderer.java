package lvjia.nadir.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import lvjia.nadir.Nadir;
import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.CloudLayer;
import lvjia.nadir.world.EarthClouds;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.weather.PlanetWeather;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;

/** At most six quads per cloud layer. Tracked plots use the terrain depth
 * buffer, remote bodies use the logarithmic sky projection. */
@EventBusSubscriber(modid = Nadir.ID, value = Dist.CLIENT)
final class AtmosphereRenderer {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            Nadir.ID, "textures/space/weather.png");
    private static final ResourceLocation VANILLA = ResourceLocation.withDefaultNamespace("textures/environment/clouds.png");
    private static final ResourceLocation SHARED = ResourceLocation.fromNamespaceAndPath(Nadir.ID, EarthClouds.SHARED);
    private static ShaderInstance shader;
    private final Entry body;
    private final double distance;
    private final Atmosphere.Limb limb;
    private final Matrix4f transform;
    private final Vector3d eye;
    private final Vector3f light;
    private final float localSun;
    private final List<CloudLayer.View> layers;

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        try (var clouds = event.getResourceProvider().open(VANILLA)) {
            EarthClouds.loadLocal(clouds);
        }
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(Nadir.ID, "weather"), DefaultVertexFormat.POSITION_TEX_COLOR),
                loaded -> shader = loaded);
    }

    AtmosphereRenderer(SkyProjection lens, Entry body, double distance, Vector3d sun, double tick, boolean tracked) {
        this.body = body;
        this.distance = distance;
        boolean terrain = body.mass() > 0;
        limb = Atmosphere.limb(body.type(), terrain, distance, lens.focalPixels);
        double scale = tracked ? 1 : lens.scale(distance, SkyProjection.extent(body, distance));
        transform = lens.transform(body, scale).rotate(body.rotation());
        eye = body.rotation().transformInverse(new Vector3d(lens.eye.x, lens.eye.y, lens.eye.z).sub(body.center()));
        light = body.rotation().transformInverse(sun.sub(body.center(), new Vector3d()).normalize().get(new Vector3f()));
        localSun = (float) PlanetAtlas.up(eye).dot(light.x, light.y, light.z);
        var client = Minecraft.getInstance();
        // Orbital-only charts do not have surface storms. Use the unfiltered shared
        // clock, not the observer's rain state (another planet may be sunny).
        float thunder = client.level != null && PlanetaryWorld.isSurface(client.level)
                && !client.options.hideLightningFlash().get() ? client.level.getThunderLevel((float) (tick - Math.floor(tick))) : 0;
        layers = CloudLayer.visible(body.type(), terrain, eye, tick, thunder);
    }

    static void draw(List<AtmosphereRenderer> skies, SkyProjection lens, Vector3d sun, boolean tracked) {
        if (skies.isEmpty()) return;
        if (skies.size() > 1) skies.sort(Comparator.comparingDouble((AtmosphereRenderer s) -> s.distance).reversed());
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, TEXTURE);
        // Opaque giant decks stop light from background stars, moons and rings.
        decks(skies, true);
        decks(skies, false);
        for (var sky : skies) {
            if (sky.body.type() == Celestial.EARTH) sky.earthClouds();
        }
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var glow = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (var sky : skies) {
            if (sky.body.type() == Celestial.SATURN) SaturnRings.draw(glow, lens, sky.body, sun, tracked);
            if (sky.limb != null) sky.limb(glow);
        }
        var data = glow.build();
        if (data != null) BufferUploader.drawWithShader(data);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static void decks(List<AtmosphereRenderer> skies, boolean opaque) {
        RenderSystem.depthMask(opaque);
        var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        // Keep the existing single batch unless an actual visible face has a pulse.
        // Flushing *in order* also preserves blending when crossing a cloud deck.
        for (var sky : skies) for (var layer : sky.layers) {
            if (layer.earth() != null || (layer.opacity() == 1) != opaque) continue;
            for (int face = 0; face < 6; face++) {
                if ((layer.faces() & 1 << face) == 0) continue;
                var flash = layer.storm() == null ? null : layer.storm().face(face);
                if (flash != null) {
                    flush(mesh);
                    shader.safeGetUniform("CloudFlash").set((float) flash.x(), (float) flash.y(),
                            (float) flash.z(), flash.strength());
                    shader.safeGetUniform("FlashInvRadius2").set((float) (1 / (PlanetWeather.FLASH_RADIUS * PlanetWeather.FLASH_RADIUS)));
                    mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                }
                sky.cloudFace(mesh, layer, face);
                if (flash != null) {
                    flush(mesh);
                    shader.safeGetUniform("CloudFlash").set(0f, 0f, 0f, 0f);
                    mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                }
            }
        }
        flush(mesh);
    }

    private static void flush(BufferBuilder mesh) {
        var data = mesh.build();
        if (data != null) BufferUploader.drawWithShader(data);
    }

    static ResourceLocation cloudTexture() {
        return Minecraft.getInstance().hasSingleplayerServer() ? VANILLA : SHARED;
    }

    // The near view uses LevelRenderer's actual cloud mesh. From orbit,
    // project the tops of the same cells once onto each visible cube face.
    private void earthClouds() {
        if (Minecraft.getInstance().options.getCloudsType() == CloudStatus.OFF) return;
        var layer = layers.getFirst();
        if (body.mass() > 0 && layer.faces() == 0x3f) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, cloudTexture());
        var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float radius = (float) layer.radius();
        float span = EarthClouds.CELLS / 256f;
        for (int face = 0; face < 6; face++) {
            if ((layer.faces() & 1 << face) == 0) continue;
            float sun = .25f + .75f * Math.max(0, SpaceRenderer.NORMALS[face].dot(light));
            float u = (float) EarthClouds.u(face, layer.phase());
            float v = (float) EarthClouds.v(face);
            for (int i = 0; i < 4; i++) {
                int corner = SpaceRenderer.CORNERS[face][i];
                int x = (corner & 1) * 2 - 1, y = (corner & 2) - 1, z = (corner & 4) / 2 - 1;
                mesh.addVertex(transform, x * radius, y * radius, z * radius)
                        .setUv(u + (i == 1 || i == 2 ? span : 0), v + (i >= 2 ? span : 0))
                        .setColor(sun, sun, sun, layer.opacity());
            }
        }
        BufferUploader.drawWithShader(mesh.buildOrThrow());
    }

    private void cloudFace(BufferBuilder mesh, CloudLayer.View layer, int face) {
        float radius = (float) layer.radius();
        // Looking up from below a cloud, use local daylight across the
        // entire sky instead of showing the unlit walls beyond the horizon.
        float cosine = layer.faces() == 0x3f ? localSun : SpaceRenderer.NORMALS[face].dot(light);
        float sun = .25f + .75f * Math.max(0, cosine);
        for (int corner : SpaceRenderer.CORNERS[face]) {
            int x = corner & 1, y = (corner >> 1) & 1, z = corner >> 2;
            mesh.addVertex(transform, (2 * x - 1) * radius, (2 * y - 1) * radius, (2 * z - 1) * radius)
                    .setUv(layer.phase(), layer.row() + sun * .5f)
                    .setColor((float) x, y, z, layer.opacity());
        }
    }

    // Exit surfaces are depth-tested against terrain, leaving a sunlit rim.
    private void limb(BufferBuilder mesh) {
        for (int band = 1; band < limb.bands(); band++) {
            float radius = (float) limb.radius(band);
            if (Math.abs(eye.get(eye.maxComponent())) <= radius) break;
            int exits = ~CloudLayer.facing(eye, radius);
            for (int face = 0; face < 6; face++) {
                if ((exits & 1 << face) == 0) continue;
                for (int corner : SpaceRenderer.CORNERS[face]) {
                    int x = (corner & 1) * 2 - 1, y = (corner & 2) - 1, z = (corner & 4) / 2 - 1;
                    int alpha = limb.alpha(band, corner, light);
                    mesh.addVertex(transform, x * radius, y * radius, z * radius).setColor(limb.color() | alpha << 24);
                }
            }
        }
    }
}
