package lvjia.nadir.client;

import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartTrack;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import dev.ryanhcode.sable.mixinhelpers.camera.camera_rotation.EntitySubLevelRotationHelper;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.network.SystemSnapshot.Entry;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.world.Atmosphere;
import lvjia.nadir.world.CloudLayer;
import lvjia.nadir.world.EarthClouds;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.PlanetDaylight;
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
    private final Quaternionf cloudRotation = new Quaternionf();
    private final Vector3d cloudEye = new Vector3d();
    private int cloudFace = -1;
    private final SurfaceWeatherRenderer weather = new SurfaceWeatherRenderer();
    private float directSky = 1, flash;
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

    public Matrix4f skyView(Matrix4f view) {
        return active() && opacity() > 0 ? new Matrix4f(view).rotate(zenith) : view;
    }

    float galaxyVisibility() {
        float clear = 1 - opacity();
        // Skyglow extinguishes starlight faster than it obscures the Sun.
        return directSky * transmission * Mth.lerp(daylight, clear, clear * clear * clear);
    }

    public Quaternionf sunriseRotation() {
        return new Quaternionf().rotateZ((float) Math.atan2(-light.z, -light.x));
    }

    void clear() {
        cloudFace = -1;
        bodies = List.of();
        nearest = null;
        exposure = directSky = 1;
        flash = 0;
        weather.clear();
    }

    // Called before the fog pass. Camera.setup has already selected an entity,
    // but its own position and orientation still refer to the previous frame.
    void prepare(ClientLevel level, ViewportEvent.ComputeCameraAngles event) {
        var entity = event.getCamera().getEntity();
        float partial = (float) event.getPartialTick();
        var cameraFrame = ((SurfaceCamera.Source) event.getCamera()).nadir$cameraFrame();
        if (cameraFrame != null) event.setRoll(cameraFrame.roll(event.getYaw(), event.getPitch()));
        else if (entity.getVehicle() instanceof AbstractMinecart cart
                && EntitySubLevelRotationHelper.shouldCameraRotate()) {
            // Mounted view angles are local to the plot; Sable applies its full render orientation
            // *after* this event. Its existing eye-pivot interpolation and F5 clip remain untouched.
            var face = PlanetCartTrack.frame(cart);
            if (face != null && face != SurfaceFrame.TOP)
                event.setRoll(SurfaceCamera.roll(Vec3.atLowerCornerOf(face.up.getNormal()),event.getYaw(),event.getPitch()));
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
        weather.update(level, local != null && local.planet().id().equals(nearest.id()) ? local : null, partial);
        flash = weather.localFlash(level);
        directSky = (float) CloudLayer.directSky(nearest.type(), nearest.mass() > 0, height);
        // Stretch the optical height to clear Earth's procedural hills.
        air = nearest.type() == Celestial.EARTH ? Atmosphere.atAltitude(Celestial.EARTH, height * 55)
                : Atmosphere.terrain(nearest.type(), height);
        light.set(sun.center()).sub(eye.x, eye.y, eye.z);
        nearest.rotation().transformInverse(offset.set(eye.x, eye.y, eye.z).sub(nearest.center()));
        var up = local != null && local.planet().id().equals(nearest.id())
                ? local.worldUp() : nearest.rotation().transform(PlanetAtlas.up(offset));
        zenith.rotationTo(0, 1, 0, (float) up.x, (float) up.y, (float) up.z);
        zenith.transformInverse(light);
        solarTime = nearest == sun ? 0 : timeOfDay(light);
        exposure = (float) PlanetDaylight.exposure(light.lengthSquared());
        daylight = Math.clamp(0.5f + 2 * (float) Math.cos(solarTime * Math.TAU), 0, 1);
        transmission = (float) (1 / (1 + 0.22 * Math.max(0, air.pressureBar() - 1.1)));
        // Retain some coloured ambient light in the compressed giant interiors
        // so a player can distinguish the layers below the cloud deck at night.
        deepLight = Atmosphere.giant(nearest.type()) ? (1 - transmission) * 0.32f : 0;
    }

    public Vec3 atmosphere(Vec3 color) {
        if (nearest.type() == Celestial.EARTH) {
            Vec3 sky = color.scale(exposure * opacity());
            return flash > 0 ? sky.lerp(Vec3.fromRGB24(0xdce7ff), .4 * flash) : sky;
        }
        double brightness = (0.04 + 0.96 * daylight) * exposure;
        Vec3 sky = Vec3.fromRGB24(air.skyColor()).scale(Math.max(deepLight, brightness));
        return flash > 0 ? sky.lerp(Vec3.fromRGB24(0xdce7ff), .4 * flash) : sky;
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
        if (orbit()) return null;
        float[] glow = super.getSunriseColor(time, partial);
        if (glow != null && active()) {
            glow[3] *= opacity() * transmission * directSky;
            if (nearest.type() == Celestial.MARS) {
                glow[0] = 0.3f;
                glow[1] = 0.62f;
                glow[2] = 0.95f;
            }
        }
        return glow;
    }

    public void draw(ClientLevel level, float partial, Camera camera, Matrix4f view, Matrix4f projection) {
        Quaternionf billboard = camera.rotation();
        float visibility = directSky * (active() ? 1 - weather.rain(level.getRainLevel(partial)) * opacity() : 1);
        float stars = active() ? Mth.lerp(opacity(), transmission, level.getStarBrightness(partial) * 2) : 0;
        Vec3 eye = SpaceRenderer.orbitalEye(level, camera.getPosition());
        cloudFace = -1;
        if (active() && nearest.type() == Celestial.EARTH) {
            nearest.rotation().transformInverse(cloudEye.set(eye.x, eye.y, eye.z).sub(nearest.center()));
            if (Math.abs(cloudEye.get(cloudEye.maxComponent())) <= EarthClouds.TOP) {
                cloudFace = switch (PlanetAtlas.normal(cloudEye)) {
                    case SOUTH -> 0;
                    case EAST -> 1;
                    case NORTH -> 2;
                    case WEST -> 3;
                    case UP -> 4;
                    case DOWN -> 5;
                };
                // The axes match the top-left and UV directions of the orbital cube.
                cloudRotation.identity();
                if (cloudFace < 4) cloudRotation.rotateY((float) (cloudFace * Math.PI / 2)).rotateX((float) (Math.PI / 2));
                if (cloudFace == 5) cloudRotation.rotateX((float) Math.PI);
                cloudRotation.transformInverse(cloudEye);
                cloudRotation.premul(nearest.rotation());
            }
        }
        SpaceRenderer.drawSky(level, view, projection, eye, billboard, bodies, transmission * visibility, stars * visibility, partial);
    }

    public boolean localClouds() { return cloudFace >= 0; }

    public Matrix4f cloudView(Matrix4f view) {
        return new Matrix4f(view).rotate(cloudRotation).scale(EarthClouds.SCALE);
    }

    public Vector3d cloudCoordinates(ClientLevel level, int ticks, float partial) {
        double time = level.getGameTime() + (level.tickRateManager().isFrozen() ? 0.0 : (double) partial);
        double phase = (time % EarthClouds.PERIOD) / EarthClouds.PERIOD;
        double u = EarthClouds.u(cloudFace, phase) * 256 + (cloudEye.x + EarthClouds.TOP) / EarthClouds.CELL;
        double v = EarthClouds.v(cloudFace) * 256 + (cloudEye.z + EarthClouds.TOP) / EarthClouds.CELL;
        // Compensate vanilla's renderer clock and grid origin so the top is
        // stationary against the orbital texture when the observer flies up.
        return new Vector3d(12 * u - (ticks + partial) * .03f,
                getCloudHeight() + 4.33 - (EarthClouds.TOP - cloudEye.y) / EarthClouds.SCALE, 12 * (v - .33));
    }

    public void bindClouds() {
        RenderSystem.setShaderTexture(0, AtmosphereRenderer.cloudTexture());
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partial, PoseStack stack, double x, double y,
                                double z, Matrix4f view, Matrix4f projection) {
        return !localClouds();
    }

    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partial, LightTexture light,
                                     double x, double y, double z) {
        weather.draw(level, partial, x, y, z, .38f + .62f * daylight * exposure);
        // Also suppress native global-Y weather while waiting for the first snapshot.
        return true;
    }

    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        weather.sound(level, ticks, camera);
        return true;
    }

    /** Used only at vanilla *visual* call sites. Never feed a filtered value back into the
     * shared weather clock: two players can observe two different planets at once. */
    public static float visualRain(ClientLevel level, float vanilla) {
        return level.effects() instanceof PlanetSky sky ? sky.weather.rain(vanilla)
                : level.effects() instanceof SpaceRenderer ? 0 : vanilla;
    }

    public static float visualThunder(ClientLevel level, float vanilla) {
        return level.effects() instanceof PlanetSky sky ? sky.weather.thunder(vanilla)
                : level.effects() instanceof SpaceRenderer ? 0 : vanilla;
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
