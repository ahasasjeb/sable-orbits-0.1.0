package lvjia.nadir.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.weather.CloudFlash;
import lvjia.nadir.world.weather.PlanetWeather;
import lvjia.nadir.world.weather.PrecipitationField;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Vanilla weather columns are fixed to world Y. Rebase the shared local field in doubles
 * before rendering so its motion, roof tests, sky sound and the CPU camera agree. */
final class SurfaceWeatherRenderer {
    private PlanetAtlas surface;
    private long sampled = Long.MIN_VALUE, fieldTick = Long.MIN_VALUE;
    private final Vector3d sampledEye = new Vector3d(), fieldEye = new Vector3d();
    private PlanetWeather.Column column;
    private PrecipitationField field = PrecipitationField.EMPTY;
    private boolean sheltered;

    void clear() {
        surface = null;
        column = null;
        field = PrecipitationField.EMPTY;
        sampled = fieldTick = Long.MIN_VALUE;
        sheltered = true;
    }

    void update(ClientLevel level, PlanetAtlas near, float partial) {
        if (near == null || near.body().isRemoved()) { clear(); return; }
        if (surface == null || near.body() != surface.body()) clear();
        surface = near;
        long t = level.getGameTime();
        if (t != sampled || sampledEye.distanceSquared(near.local()) >= 1) {
            sampled = t;
            sampledEye.set(near.local());
            column = PlanetWeather.column(level, near, sampledEye, partial);
        }
        double radius = Math.abs(near.local().get(near.local().maxComponent()));
        sheltered = radius < column.floorRadius() || radius > column.ceilingRadius();
    }

    float rain(float vanilla) {
        return column != null && column.weather().intensity() > 0 ? vanilla : 0;
    }
    float thunder(float vanilla) {
        // Giant lightning is intracloud: never dim every player's fog/lightmap on that body.
        return surface != null && surface.planet().type() == Celestial.EARTH && column.weather().thunder() > 0 ? vanilla : 0;
    }

    float localFlash(ClientLevel level) {
        if (column == null || sheltered || column.weather().thunder() == 0
                || Minecraft.getInstance().options.hideLightningFlash().get()) return 0;
        return CloudFlash.local(surface.planet().type(), column.up(), level.getGameTime(),
                surface.local(), column.weather().thunder());
    }

    void sound(ClientLevel level, int tick, Camera camera) {
        if (tick % 27 != 0 || surface == null || sheltered || column == null ||
                column.weather().precipitation() != PlanetWeather.Precipitation.RAIN ||
                camera.getFluidInCamera() != FogType.NONE) return;
        var p = camera.getPosition();
        level.playLocalSound(p.x, p.y, p.z, SoundEvents.WEATHER_RAIN, SoundSource.WEATHER,
                .14f * column.weather().intensity(), .95f + level.random.nextFloat() * .08f, false);
    }

    void draw(ClientLevel level, float partial, double x, double y, double z, float brightness) {
        if (surface == null || level.getRainLevel(partial) <= 0 || !(surface.body() instanceof ClientSubLevel body)
                || body.isRemoved()) return;
        var kind = surface.planet().type();
        if (kind != Celestial.EARTH && kind != Celestial.TITAN) return;
        var pose = body.renderPose(partial);
        var anchor = body.getPlot().getCenterBlock();
        var eye = pose.transformPositionInverse(new Vector3d(x, y, z)).sub(
                anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5);
        long tick = level.getGameTime();
        if (fieldTick != tick || fieldEye.distanceSquared(eye) >= 1) {
            fieldTick = tick;
            fieldEye.set(eye);
            field = PrecipitationField.capture(level, surface, eye, partial);
        }
        if (field.empty()) return;
        // Only the rotation and scale remain after subtracting the eye in plot space.
        var transform = new Matrix4f().rotation(new Quaternionf(pose.orientation()))
                .scale((float)pose.scale().x(), (float)pose.scale().y(), (float)pose.scale().z());
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(Minecraft.useShaderTransparency());
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        var side = new Vector3d();
        field.visit(eye, tick + (level.tickRateManager().isFrozen() ? 0d : partial),
                (precipitation, px, py, pz, up, width, length, alpha) -> {
                    double dx = px - eye.x, dy = py - eye.y, dz = pz - eye.z;
                    int ux = up.getStepX(), uy = up.getStepY(), uz = up.getStepZ();
                    side.set(uy * dz - uz * dy, uz * dx - ux * dz, ux * dy - uy * dx);
                    if (side.lengthSquared() < 1e-9) side.set(uy == 0 ? 0 : 1, uy == 0 ? 1 : 0, 0);
                    side.normalize(width);
                    int rgb = PrecipitationField.rgb(precipitation);
                    int argb = Math.round(255 * alpha) << 24 | Math.round((rgb >> 16) * brightness) << 16
                            | Math.round((rgb >> 8 & 255) * brightness) << 8 | Math.round((rgb & 255) * brightness);
                    vertex(mesh, transform, dx, dy, dz, side, up, -1, -length, argb);
                    vertex(mesh, transform, dx, dy, dz, side, up,  1, -length, argb);
                    vertex(mesh, transform, dx, dy, dz, side, up,  1,  length, argb);
                    vertex(mesh, transform, dx, dy, dz, side, up, -1,  length, argb);
                });
        var data = mesh.build();
        if (data != null) BufferUploader.drawWithShader(data);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void vertex(BufferBuilder mesh, Matrix4f transform, double x, double y, double z,
                               Vector3d side, Direction up, int sign, double h, int argb) {
        mesh.addVertex(transform, (float)(x + sign*side.x + h*up.getStepX()),
                (float)(y + sign*side.y + h*up.getStepY()), (float)(z + sign*side.z + h*up.getStepZ())).setColor(argb);
    }
}
