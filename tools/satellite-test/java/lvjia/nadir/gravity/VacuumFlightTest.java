package lvjia.nadir.gravity;

import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.UUID;

/** Exercise the player tick event and vanilla ability packets rather than just a flight-policy predicate. */
public final class VacuumFlightTest {
    private static final GameProfile PROFILE = new GameProfile(UUID.fromString("57ac37c0-56ab-4c68-9226-1b8f91a0d101"), "GravityPilot");

    private static ServerPlayer creative(ServerLevel level) {
        var player = new FakePlayer(level, PROFILE);
        player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        return player;
    }

    private static void tickAt(ServerPlayer player, Vec3 point) {
        player.setPos(point);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Pre(player));
    }

    private static void manualFlight(ServerPlayer player, boolean flying) {
        var input = new Abilities();
        input.flying = flying;
        player.connection.handlePlayerAbilities(new ServerboundPlayerAbilitiesPacket(input));
    }

    private static void field(ServerLevel level, GravityGenerator gen, boolean on, GravityGenerator.Mode mode) {
        gen.configure(on, mode, 4, 100);
        GravityGenerator.tick(level, gen.getBlockPos(), gen.getBlockState(), gen);
    }

    private static void move(ServerSubLevelContainer container, ServerSubLevel body, int x, int y, int z, double yaw) {
        // The same physical teleport and bounds update used by fleet/workshop spawns.
        var pose = body.logicalPose();
        pose.rotationPoint().set(body.getMassTracker().getCenterOfMass());
        pose.position().set(x, y, z);
        pose.orientation().rotationY(yaw);
        container.physicsSystem().getPipeline().teleport(body, pose.position(), pose.orientation());
        body.updateLastPose();
        body.updateBoundingBox();
        body.forceUpdateGlobalBounds();
    }

    static void run(GameTestHelper h, ServerSubLevelContainer container, ServerSubLevel body, GravityGenerator gen) {
        var level = container.getLevel();
        var pilot = creative(level);
        var packets = new ArrayList<ClientboundPlayerAbilitiesPacket>();
        pilot.connection = new ServerGamePacketListenerImpl(level.getServer(), pilot.connection.getConnection(), pilot,
                CommonListenerCookie.createInitial(PROFILE, false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundPlayerAbilitiesPacket abilities) packets.add(abilities);
            }
        };
        var at = gen.getBlockPos();
        // Fit both devices before taking world-space measurements; replacing a hull
        // block changes the rigid body's mass distribution and can adjust its pose.
        var secondPos = at.east();
        level.setBlockAndUpdate(secondPos, GravityDevices.GENERATOR.get().defaultBlockState());
        var second = (GravityGenerator) level.getBlockEntity(secondPos);
        field(level, second, false, GravityGenerator.Mode.OPEN);
        // Feet just above the deck, with headroom for a full-height standing player.
        var cell = Vec3.atBottomCenterOf(at.east(2).above()).add(0, 0.1, 0);
        move(container, body, 400, 192, 400, 0.7);
        var old = body.logicalPose().transformPosition(cell);
        // Move the cabin into another physical chunk, then rotate the off-centre sealed cell.
        move(container, body, 466, 190, 448, 2.0);
        field(level, gen, true, GravityGenerator.Mode.SEALED);
        var cabin = body.logicalPose().transformPosition(cell);
        var flight = pilot.getAbilities();
        tickAt(pilot, old);
        h.assertTrue(flight.flying && pilot.getGravity() == 0, "Creative did not enter vacuum flight");
        tickAt(pilot, cabin);
        tickAt(pilot, cabin);
        h.assertTrue(!flight.flying && flight.mayfly && pilot.getGravity() > 0, "Vacuum flight survived entry into moving cabin");
        h.assertTrue(packets.size() == 2 && packets.get(0).isFlying() && !packets.get(1).isFlying() && packets.get(1).canFly(),
                "Expected one authoritative abilities packet per transition, with creative permission intact");
        pilot.setDeltaMovement(Vec3.ZERO);
        pilot.travel(Vec3.ZERO);
        h.assertTrue(pilot.getDeltaMovement().y < 0, "Creative player did not start falling in cabin");

        manualFlight(pilot, true);
        tickAt(pilot, cabin);
        tickAt(pilot, old);
        tickAt(pilot, cabin);
        h.assertTrue(flight.flying && packets.size() == 2, "Stole creative flight that was already active");
        manualFlight(pilot, false);
        // Another device forms an overlapping sphere. Leaving one field is not leaving gravity.
        field(level, second, true, GravityGenerator.Mode.OPEN);
        field(level, gen, false, GravityGenerator.Mode.SEALED);
        h.assertTrue(second.contains(cabin), "Overlap fixture is outside second field: point=" + cabin + " center=" + second.worldCenter());
        tickAt(pilot, cabin);
        h.assertTrue(!flight.flying && pilot.getGravity() > 0, "Disabled one field but lost the overlapping field: flying=" + flight.flying + " gravity=" + pilot.getGravity());
        field(level, second, false, GravityGenerator.Mode.OPEN);
        tickAt(pilot, cabin);
        h.assertTrue(flight.flying && pilot.getGravity() == 0, "Final field switched off but vacuum flight did not resume");

        var saved = pilot.saveWithoutId(new CompoundTag());
        var rejoined = creative(level);
        rejoined.load(saved);
        h.assertTrue(rejoined.getAbilities().flying, "Test did not reload saved flight");
        field(level, second, true, GravityGenerator.Mode.OPEN);
        tickAt(rejoined, cabin);
        h.assertTrue(!rejoined.getAbilities().flying && rejoined.getAbilities().mayfly, "Lost vacuum ownership across login");
        pilot.setServerLevel(h.getLevel());
        tickAt(pilot, Vec3.atCenterOf(h.absolutePos(BlockPos.ZERO)));
        h.assertTrue(!flight.flying && flight.mayfly, "Vacuum flight survived leaving the space dimension");
        pilot.setServerLevel(level);

        tickAt(pilot, old); // acquire automatic flight, then change mode before returning
        pilot.gameMode.changeGameModeForPlayer(GameType.SPECTATOR);
        tickAt(pilot, cabin);
        h.assertTrue(flight.flying && flight.mayfly, "Disabled spectator flight");
        pilot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        manualFlight(pilot, true); // vanilla's packet handler rejects flight without permission
        tickAt(pilot, old);
        h.assertTrue(!flight.flying && !flight.mayfly, "Granted flight to survival player in vacuum");
        // Check the real NeoForge attribute (a mod can grant flight without setting mayfly).
        pilot.getAttribute(NeoForgeMod.CREATIVE_FLIGHT).setBaseValue(1);
        manualFlight(pilot, true);
        tickAt(pilot, old);
        tickAt(pilot, cabin);
        h.assertTrue(flight.flying && !flight.mayfly && pilot.mayFly(), "Cleared another provider's flight");
        System.out.println("VACUUM_FLIGHT moving cabin + mode + manual toggle + packet + overlap + login + dimension passed");
    }

    public static void onSatellite(GameTestHelper h, ServerLevel level, ServerSubLevel satellite) {
        var at = satellite.getPlot().getCenterBlock().above();
        h.assertTrue(level.isEmptyBlock(at), "Satellite test mount was occupied");
        try {
            level.setBlockAndUpdate(at, GravityDevices.GENERATOR.get().defaultBlockState());
            field(level, (GravityGenerator) level.getBlockEntity(at), true, GravityGenerator.Mode.OPEN);
            var cabin = satellite.logicalPose().transformPosition(Vec3.atCenterOf(at.above(2)));
            var pilot = creative(level);
            tickAt(pilot, cabin.add(32, 8, 32));
            h.assertTrue(pilot.getAbilities().flying, "Satellite approach was not in vacuum");
            tickAt(pilot, cabin);
            h.assertTrue(!pilot.getAbilities().flying && pilot.getGravity() > 0, "Satellite-mounted gravity did not release flight");
        } finally {
            level.removeBlock(at, false);
        }
        System.out.println("SATELLITE_VACUUM_FLIGHT passed");
    }
}
