package lvjia.nadir.client;

import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetDaylight;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.List;

/** Vanilla terrain, orbital terrain and the sky use one interpolated observation frame. */
public final class PlanetSky extends DimensionSpecialEffects.OverworldEffects {
    private static final Vec3 VACUUM_FOG = new Vec3(0.008, 0.012, 0.03);
    private final Quaternionf zenith = new Quaternionf();
    private final Vector3d cloudEye = new Vector3d();
    private final Matrix4f starView = new Matrix4f();
    private final Vector3d light = new Vector3d();
    private List<Entry> bodies = List.of();
    private Entry nearest;
    private Atmosphere.Sample air;
    private float solarTime;
    private float exposure = 1;
    private float transmission = 1;
    private float daylight;
    private float deepLight;

    public boolean active() { return nearest != null; }
    public boolean orbit() { return active() && opacity() == 0; }
    public float timeOfDay() { return solarTime; }
    public float exposure() { return exposure; }
    public float opacity() { return (float) air.opacity(); }
    public float daylight() { return daylight; }
    public float transmission() { return transmission; }
    public Matrix4f starView() { return starView; }

    public Matrix4f skyView(Matrix4f view) {
        return active() && opacity() > 0 ? new Matrix4f(view).rotate(zenith) : view;
    }

    public double cloudCoordinate(int axis, double original) {
        return clouds() > 0 ? cloudEye.get(axis) : original;
    }

    float galaxyVisibility() {
        float clear = 1 - opacity();
        // Skyglow extinguishes starlight faster than it obscures the Sun.
        return transmission * Mth.lerp(daylight, clear, clear * clear * clear);
    }

    public Quaternionf sunriseRotation() {
        return new Quaternionf().rotateZ((float) Math.atan2(-light.z, -light.x));
    }

    void clear() {
        bodies = List.of();
        nearest = null;
        exposure = 1;
    }

    // Called before the fog pass. Camera.setup has already selected an entity,
    // but its own position and orientation still refer to the previous frame.
    void prepare(ClientLevel level, ViewportEvent.ComputeCameraAngles event) {
        var entity = event.getCamera().getEntity();
        float partial = (float) event.getPartialTick();
        if (entity instanceof Player player) {
            var surface = SurfaceWalker.surface(player);
            if (surface != null) {
                var view = new Quaternionf().rotationYXZ((float) Math.toRadians(180 - event.getYaw()),
                        (float) Math.toRadians(-event.getPitch()), 0);
                var localUp = view.transformInverse(SurfaceWalker.interpolatedUp(surface, player, partial).get(new Vector3f()));
                event.setRoll((float) Math.toDegrees(Math.atan2(localUp.x, localUp.y)));
            }
        }
        Vec3 eye = SpaceRenderer.orbitalEye(level, entity.getEyePosition(partial));
        bodies = SpaceRenderer.frame(level, partial, true);
        nearest = null;
        Entry sun = null;
        double height = Double.POSITIVE_INFINITY;
        Vector3d offset = new Vector3d();
        for (Entry body : bodies) {
            if (body.type() == Celestial.SUN) sun = body;
            if (body.side() <= 0) continue;
            // The dominant component is the perpendicular distance to a cube face.
            body.rotation().transformInverse(offset.set(eye.x, eye.y, eye.z).sub(body.center()));
            double altitude = Math.abs(offset.get(offset.maxComponent())) - body.side() * 0.5;
            if (altitude < height) {
                height = altitude;
                nearest = body;
            }
        }
        if (nearest == null || sun == null) {
            clear();
            return;
        }
        var local = PlanetAtlas.near(entity);
        if (local != null && local.planet().id().equals(nearest.id())) {
            height = local.altitude();
        }
        // Give the playable Earth room for hills and a vanilla cloud layer.
        double km = height * (nearest.type() == Celestial.EARTH ? 55 : Celestial.TERRAIN_KM);
        air = Atmosphere.atAltitude(nearest.type(), km);
        light.set(sun.center()).sub(eye.x, eye.y, eye.z);
        nearest.rotation().transformInverse(offset.set(eye.x, eye.y, eye.z).sub(nearest.center()));
        var up = local != null ? local.worldUp() : nearest.rotation().transform(PlanetAtlas.up(offset));
        zenith.rotationTo(0, 1, 0, (float) up.x, (float) up.y, (float) up.z);
        zenith.transformInverse(light);
        cloudEye.set(eye.x, eye.y, eye.z).sub(nearest.center());
        zenith.transformInverse(cloudEye);
        cloudEye.y = getCloudHeight() - 20 + height;
        solarTime = nearest == sun ? 0 : timeOfDay(light);
        exposure = (float) PlanetDaylight.exposure(light.lengthSquared());
        daylight = Math.clamp(0.5f + 2 * (float) Math.cos(solarTime * Math.TAU), 0, 1);
        transmission = (float) (1 / (1 + 0.22 * Math.max(0, air.pressureBar() - 1.1)));
        // Retain some coloured ambient light in the compressed giant interiors
        // so a player can distinguish the layers below the cloud deck at night.
        deepLight = Atmosphere.giant(nearest.type()) ? (1 - transmission) * 0.32f : 0;
    }

    public Vec3 atmosphere(Vec3 color) {
        if (nearest.type() == Celestial.EARTH) return color.scale(exposure * opacity());
        double brightness = (0.04 + 0.96 * daylight) * exposure;
        return Vec3.fromRGB24(air.skyColor()).scale(Math.max(deepLight, brightness));
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 color, float brightness) {
        if (!active()) return super.getBrightnessDependentFogColor(color, brightness);
        if (opacity() == 0) return VACUUM_FOG;
        Vec3 incoming = nearest.type() == Celestial.EARTH ? color : Vec3.fromRGB24(air.fogColor());
        return super.getBrightnessDependentFogColor(incoming, Math.max(deepLight, brightness * exposure));
    }

    void fog(ViewportEvent.RenderFog event, float vacuumFar) {
        float near = event.getNearPlaneDistance();
        float far = event.getFarPlaneDistance();
        float density = (float) Math.log1p(Math.max(0, air.pressureBar() - 1.1));
        float denseFar = Math.max(2, far / (1 + density * density * 0.4f));
        float blend = 1 - galaxyVisibility();
        event.setNearPlaneDistance(Mth.lerp(blend, vacuumFar * 0.9f, near / (1 + density * density * 2)));
        event.setFarPlaneDistance(Mth.lerp(blend, vacuumFar, denseFar));
    }

    @Override
    public float[] getSunriseColor(float time, float partial) {
        if (active() && (orbit() || opacity() == 0)) return null;
        float[] glow = super.getSunriseColor(time, partial);
        if (glow != null && active()) {
            glow[3] *= opacity() * transmission;
            if (nearest.type() == Celestial.MARS) {
                glow[0] = 0.3f;
                glow[1] = 0.62f;
                glow[2] = 0.95f;
            }
        }
        return glow;
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partial, Matrix4f view, Camera camera,
                             Matrix4f projection, boolean foggy, Runnable setupFog) {
        starView.set(view);
        // Vanilla still provides sky gradients, star masks, weather and blindness.
        return false;
    }

    public void draw(ClientLevel level, float partial, Camera camera, Matrix4f projection) {
        Quaternionf billboard = camera.rotation();
        float visibility = transmission;
        if (nearest.type() == Celestial.EARTH) visibility *= 1 - level.getRainLevel(partial) * opacity();
        Vec3 eye = SpaceRenderer.orbitalEye(level, camera.getPosition());
        SpaceRenderer.drawSky(level, starView, projection, eye, billboard, bodies, visibility);
    }

    public float clouds() {
        return active() && nearest.type() == Celestial.EARTH ? opacity() : 0;
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partial, PoseStack stack, double x, double y,
                                double z, Matrix4f view, Matrix4f projection) {
        return active() && clouds() < 0.01f;
    }

    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partial, LightTexture light,
                                     double x, double y, double z) {
        return active();
    }

    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        return active();
    }

    @Override
    public void adjustLightmapColors(ClientLevel level, float partial, float darken, float flicker, float sky,
                                     int blockLevel, int skyLevel, Vector3f colors) {
        if (active() && deepLight > 0) {
            float amount = deepLight * (1 - blockLevel / 15f) / 255;
            int rgb = air.fogColor();
            colors.add((rgb >> 16 & 255) * amount, (rgb >> 8 & 255) * amount, (rgb & 255) * amount);
        }
        if (!orbit()) return;
        float reflected = (1 - opacity()) * (1 - blockLevel / 15f);
        colors.add(0.18f * reflected, 0.2f * reflected, 0.24f * reflected);
    }

    static float timeOfDay(Vector3d light) {
        if (light.lengthSquared() == 0) return 0;
        double angle = Math.acos(Math.clamp(light.y / light.length(), -1, 1)) / Math.TAU;
        return (float) (light.x > 0 ? 1 - angle : angle);
    }
}
