package lvjia.nadir.world;

import dev.ryanhcode.sable.Sable;
import lvjia.nadir.world.motion.SurfaceThrows;
import lvjia.nadir.world.rail.PlanetCartTrack;
import lvjia.nadir.world.motion.SurfaceFloat;
import lvjia.nadir.Nadir;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.OrbitMath;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.joml.Vector3d;

@EventBusSubscriber(modid = Nadir.ID)
public final class PlanetaryWorld {
    public static final ResourceLocation SURFACE = ResourceLocation.fromNamespaceAndPath(Nadir.ID, "planetary");
    private static final ResourceKey<Level> ORBIT = ResourceKey.create(Registries.DIMENSION, Nadir.SPACE);

    private PlanetaryWorld() {}

    public static boolean isSurface(Level level) {
        return level.dimension() == Level.OVERWORLD && level.dimensionType().effectsLocation().equals(SURFACE);
    }

    public static ServerLevel orbit(MinecraftServer server) {
        return isSurface(server.overworld()) ? server.overworld() : server.getLevel(ORBIT);
    }

    public static boolean inOrbit(Level level, double x, double z) {
        return Nadir.isSpace(level);
    }

    public static boolean inOrbit(Entity entity) {
        return Nadir.isSpace(entity.level());
    }

    @SubscribeEvent
    public static void inheritFrame(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Nadir.isSpace(level) || event.loadedFromDisk()) return;
        var entity = event.getEntity();
        if (entity instanceof Player || !inOrbit(entity)) return;
        // The actual releasing player already supplied its chart, direction and position.
        if (entity instanceof SurfaceThrows.Drop item && item.nadir$consumeSurfaceRelease()) return;
        // Thrown objects and dropped items originate in the same chart as
        // their owner, even millions of blocks above the ecliptic.
        var origin = entity instanceof Projectile shot && shot.getOwner() != null
                ? shot.getOwner() : level.getNearestPlayer(entity, 16);
        if (origin != null) OrbitalSpace.setOffset(entity, OrbitalSpace.offset(origin));
        if (entity instanceof ItemEntity drop && drop.getOwner() == null && isSurface(level)) {
            var surface = PlanetAtlas.near(drop);
            if (surface == null) return;
            // Block drops start with vanilla's upward toss in world coordinates.
            var toss = drop.getDeltaMovement();
            var up = surface.worldUp();
            var local = new org.joml.Quaterniond().rotationTo(0, 1, 0, up.x, up.y, up.z)
                    .transform(new Vector3d(toss.x, toss.y, toss.z));
            drop.setDeltaMovement(local.x, local.y, local.z);
        }
    }

    @SubscribeEvent
    public static void naturalSpawn(MobSpawnEvent.PositionCheck event) {
        MobSpawnType type = event.getSpawnType();
        if (type != MobSpawnType.NATURAL && type != MobSpawnType.CHUNK_GENERATION
                && type != MobSpawnType.PATROL && type != MobSpawnType.EVENT) return;
        if (inOrbit(event.getEntity())) event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        Level level = entity.level();
        if (!entity.isAlive() || entity.isPassenger() || !Nadir.isSpace(level)) return;
        // A retained minecart is stored IN its Sable plot. Its coordinates are not orbital
        // world coordinates: rebasing them, or applying another body impulse, moves the rails out from under it.
        if (entity instanceof AbstractMinecart cart && PlanetCartTrack.frame(cart) != null) return;
        if (!level.isClientSide) OrbitalSpace.wrap(entity);
        boolean remote = level.isClientSide && !entity.isControlledByLocalInstance();
        if (!isSurface(level) || (remote && !(entity instanceof SurfaceThrows.Falling))
                || entity.isNoGravity() || GravityFields.active(entity)) return;
        var surface = PlanetAtlas.near(entity);
        if (surface != null) {
            if (entity instanceof Player || entity instanceof SurfaceFloat.Handled bobber && bobber.nadir$usingFloatFrame()) return;
            if ((entity instanceof ItemEntity || entity instanceof ExperienceOrb)
                    && Sable.HELPER.getTrackingSubLevel(entity) == null && !level.isClientSide) {
                // Airborne loot has no Sable support until it touches ground.
                // Carry it through the same orbital translation and spin as its source.
                var body = surface.body();
                var local = body.lastPose().transformPositionInverse(entity.position());
                entity.setPos(body.logicalPose().transformPosition(local));
            }
            double g = entity instanceof SurfaceThrows.Falling shot ? shot.nadir$defaultThrowGravity() : .04;
            var down = surface.worldUp().mul(-g * surface.gravity());
            entity.setDeltaMovement(entity.getDeltaMovement().add(down.x, down.y, down.z));
            return;
        }
        if (remote || entity instanceof Player player && player.getAbilities().flying) return;
        double x = entity.getX(), y = entity.getY() + OrbitalSpace.offset(entity), z = entity.getZ();
        double ax = 0, ay = 0, az = 0;
        for (var planet : GravityFields.planets(level)) {
            var center = planet.center();
            double dx = center.x - x, dy = center.y - y, dz = center.z - z;
            double r2 = dx * dx + dy * dy + dz * dz;
            if (r2 < 1e-8) continue;
            if (r2 < 3 * planet.side() * planet.side()) Atmosphere.orbitDrag(entity, planet, dx, dy, dz);
            double factor = OrbitMath.testParticleFactor(r2, planet.mass(), OrbitMath.SOLAR_G) / 400;
            ax += dx * factor;
            ay += dy * factor;
            az += dz * factor;
        }
        entity.setDeltaMovement(entity.getDeltaMovement().add(ax, ay, az));
    }

    public static void followFlight(Player player) {
        var level = player.level();
        if (!player.getAbilities().flying || !isSurface(level) || !level.tickRateManager().runsNormally()
                || Sable.HELPER.getTrackingOrVehicleSubLevel(player) != null || GravityFields.active(player)) return;
        double x = player.getX(), y = player.getEyeY() + OrbitalSpace.offset(player), z = player.getZ();
        Vector3d velocity = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var planet : GravityFields.planets(level)) {
            double reach = Math.max(16, planet.side() * 5);
            double d = planet.center().distanceSquared(x, y, z);
            if (d < nearest && d < reach * reach) {
                velocity = planet.velocity();
                nearest = d;
            }
        }
        if (velocity != null) player.move(MoverType.SELF,
                new Vec3(velocity.x / 20, velocity.y / 20, velocity.z / 20));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isSurface(player.level())) return;
        if (!player.getPersistentData().getBoolean("sable_orbits:arrived")) {
            if (PlanetTravel.land(player, Celestial.EARTH, Direction.UP)) {
                player.getPersistentData().putBoolean("sable_orbits:arrived", true);
            }
        } else PlanetTravel.syncFrame(player);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isSurface(player.level())) return;
        player.getPersistentData().putBoolean("sable_orbits:arrived", true);
        if (Sable.HELPER.getTrackingSubLevel(player) == null) PlanetTravel.land(player, Celestial.EARTH, Direction.UP);
    }
}
