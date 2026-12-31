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
import lvjia.nadir.world.PlanetAtlas;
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
    private static ShaderInstance shader;
    private final Entry body;
    private final double distance;
    private final double haze;
    private final Matrix4f transform;
    private final Vector3d eye;
    private final Vector3f light;
    private final float localSun;
    private final List<CloudLayer.View> layers;

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(Nadir.ID, "weather"), DefaultVertexFormat.POSITION_TEX_COLOR),
                loaded -> shader = loaded);
    }

    AtmosphereRenderer(SkyProjection lens, Entry body, double distance, Vector3d sun, double tick, boolean tracked) {
        this.body = body;
        this.distance = distance;
        boolean terrain = body.mass() > 0;
        haze = Atmosphere.hazeHeight(body.type(), terrain);
        double scale = tracked ? 1 : lens.scale(distance, SkyProjection.extent(body, distance));
        transform = lens.transform(body, scale).rotate(body.rotation());
        eye = body.rotation().transformInverse(new Vector3d(lens.eye.x, lens.eye.y, lens.eye.z).sub(body.center()));
        light = body.rotation().transformInverse(sun.sub(body.center(), new Vector3d()).normalize().get(new Vector3f()));
        localSun = (float) PlanetAtlas.up(eye).dot(light.x, light.y, light.z);
        layers = CloudLayer.visible(body.type(), terrain, eye, tick);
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
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var glow = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (var sky : skies) {
            if (sky.body.type() == Celestial.SATURN) SaturnRings.draw(glow, lens, sky.body, sun, tracked);
            if (sky.body.side() * lens.focalPixels >= 10 * sky.distance) sky.limb(glow, lens.focalPixels);
        }
        var data = glow.build();
        if (data != null) BufferUploader.drawWithShader(data);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static void decks(List<AtmosphereRenderer> skies, boolean opaque) {
        RenderSystem.depthMask(opaque);
        var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (var sky : skies) for (var layer : sky.layers) {
            if ((layer.opacity() == 1) == opaque) sky.cloud(mesh, layer);
        }
        var data = mesh.build();
        if (data != null) BufferUploader.drawWithShader(data);
    }

    private void cloud(BufferBuilder mesh, CloudLayer.View layer) {
        float radius = (float) layer.radius();
        for (int face = 0; face < 6; face++) {
            if ((layer.faces() & 1 << face) == 0) continue;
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
    }

    // Exit surfaces are depth-tested against terrain, leaving a sunlit rim.
    private void limb(BufferBuilder mesh, double focalPixels) {
        double half = body.side() * .5;
        double altitude = Math.abs(eye.get(eye.maxComponent())) - half;
        if (altitude <= 0) return;
        var air = Atmosphere.atAltitude(body.type(), 0);
        int bands = Math.clamp((int) Math.ceil(haze * focalPixels / distance), 4, 24);
        for (int band = 1; band <= bands; band++) {
            double height = haze * band / bands;
            if (altitude <= height) break;
            float radius = (float) (half + height);
            double density = 480 * air.opacity() * (1 - height / haze) / bands;
            for (int face = 0; face < 6; face++) {
                Vector3f normal = SpaceRenderer.NORMALS[face];
                if (eye.dot(normal.x, normal.y, normal.z) >= radius) continue;
                for (int corner : SpaceRenderer.CORNERS[face]) {
                    int x = (corner & 1) * 2 - 1, y = (corner & 2) - 1, z = (corner & 4) / 2 - 1;
                    double sun = Math.clamp(.55 + .58 * light.dot(x, y, z), .12, 1);
                    int alpha = (int) Math.round(density * sun);
                    mesh.addVertex(transform, x * radius, y * radius, z * radius).setColor(air.skyColor() | alpha << 24);
                }
            }
        }
    }
}
