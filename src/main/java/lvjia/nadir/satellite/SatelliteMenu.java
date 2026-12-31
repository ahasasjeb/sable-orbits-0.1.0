package lvjia.nadir.satellite;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.universe.Celestial;
import lvjia.nadir.universe.SolarSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3d;

import java.util.List;
import java.util.function.IntSupplier;

final class SatelliteMenu extends AbstractContainerMenu {
    enum Action {
        PREVIOUS_GROUP, PREVIOUS, NEXT, NEXT_GROUP,
        MINUS_TEN, MINUS_ONE, PLUS_ONE, PLUS_TEN,
        BACK_30, BACK_5, FORWARD_5, FORWARD_30, APPLY
    }

    private final SolarSystem solar;
    private final ServerSubLevel body;
    private final BlockPos pos;
    private final List<SolarSystem.Target> targets;
    private int selection;
    private double radius;
    private int phase;
    private boolean editedPhase;

    final DataSlot type, number, distance, fraction, angle, massLow, massHigh, charge;

    SatelliteMenu(int id, Inventory inventory) {
        this(id, null, null, null);
    }

    SatelliteMenu(int id, SolarSystem solar, ServerSubLevel body, BlockPos pos) {
        super(Workshop.MENU.get(), id);
        this.solar = solar;
        this.body = body;
        this.pos = pos;
        targets = solar == null ? List.of() : solar.targets(SubLevelContainer.getContainer(body.getLevel()));
        if (!targets.isEmpty()) {
            for (int i = 0; i < targets.size(); i++) {
                if (targets.get(i).id().equals(solar.flight.target)) selection = i;
            }
            radius = Math.max(targets.get(selection).minimum(), solar.flight.radius);
        }
        type = field(() -> targets.isEmpty() ? -1 : targets.get(selection).type().ordinal());
        number = field(() -> selection + 1);
        distance = field(() -> (int) radius);
        fraction = field(() -> (int) Math.round((radius - (int) radius) * 1000));
        angle = field(this::degrees);
        charge = field(() -> (int) (100 * solar.flight.power.charge / PowerBus.CAPACITY));
        massLow = field(() -> mass() & 0xffff);
        massHigh = field(() -> mass() >>> 16);
    }

    private int mass() {
        return (int) Math.min(Integer.MAX_VALUE, Math.round(body.getMassTracker().getMass() * 10));
    }

    private int degrees() {
        return editedPhase ? phase : Math.floorMod((int) Math.round(Math.toDegrees(solar.flight.phase)), 360);
    }

    private DataSlot field(IntSupplier getter) {
        if (body == null) return addDataSlot(DataSlot.standalone());
        return addDataSlot(new DataSlot() {
            @Override public int get() { return getter.getAsInt(); }
            @Override public void set(int value) {}
        });
    }

    private void select(int step) {
        selection = Math.floorMod(selection + step, targets.size());
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (body == null || targets.isEmpty() || !stillValid(player) || !player.mayBuild()
                || button < 0 || button >= Action.values().length) return false;
        Action action = Action.values()[button];
        var target = targets.get(selection);
        switch (action) {
            case PREVIOUS_GROUP, NEXT_GROUP -> {
                // Page through named bodies in tens and belts in hundreds.
                int count = target.type().fragment() ? 100 : 10;
                for (int i = 0; i < count; i++) {
                    select(action == Action.PREVIOUS_GROUP ? -1 : 1);
                    Celestial next = targets.get(selection).type();
                    if (next.fragment() != target.type().fragment() || next.fragment() && next != target.type()) break;
                }
            }
            case PREVIOUS -> select(-1);
            case NEXT -> select(1);
            case MINUS_TEN -> radius -= 10;
            case MINUS_ONE -> radius--;
            case PLUS_ONE -> radius++;
            case PLUS_TEN -> radius += 10;
            case BACK_30, BACK_5, FORWARD_5, FORWARD_30 -> {
                int step = action == Action.BACK_30 || action == Action.FORWARD_30 ? 30 : 5;
                phase = Math.floorMod(degrees() + (action == Action.BACK_30 || action == Action.BACK_5 ? -step : step), 360);
                editedPhase = true;
            }
            case APPLY -> {
                if (solar.flight.onMission()) {
                    player.displayClientMessage(solar.flight.landing().status(), true);
                    return false;
                }
                if (!solar.available(SubLevelContainer.getContainer(body.getLevel()), target)) {
                    player.displayClientMessage(Component.translatable("satellite.unavailable"), true);
                    return false;
                }
                if (!target.id().equals(solar.flight.target) || radius != solar.flight.radius || editedPhase
                        || !"orbit".equals(solar.flight.mission) || !"level".equals(solar.flight.attitude)
                        || !solar.flight.avoid) {
                    if (!solar.flight.spend(12)) {
                        player.displayClientMessage(Component.translatable("satellite.empty"), true);
                        return false;
                    }
                    var center = body.logicalPose().position();
                    player.level().playSound(null, center.x, center.y, center.z,
                            SatelliteSounds.BURN.get(), SoundSource.BLOCKS, 0.55f, 1);
                    double e = solar.flight.eccentricity;
                    double inclination = solar.flight.inclination;
                    double node = solar.flight.node;
                    boolean sameTarget = target.id().equals(solar.flight.target);
                    solar.flight.configure(target.id(), radius, editedPhase ? Math.toRadians(phase) : solar.flight.phase);
                    if (sameTarget) {
                        solar.flight.inclination = inclination;
                        solar.flight.node = node;
                        solar.flight.eccentricity = Math.min(e, 1 - target.minimum() / radius);
                    }
                }
                player.playNotifySound(SatelliteSounds.CONFIRM.get(), SoundSource.PLAYERS, 0.42f, 1);
                player.closeContainer();
                return true;
            }
        }
        double minimum = targets.get(selection).minimum() / (1 - StationKeeping.DEFAULT_ECCENTRICITY);
        radius = Math.clamp(radius, Math.ceil(minimum), StationKeeping.MAX_RADIUS);
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        if (body == null) return true;
        if (body.isRemoved() || body.getLevel() != player.level() || !body.getUniqueId().equals(solar.flight.craft)
                || !(player.level().getBlockState(pos).getBlock() instanceof SatelliteBlock)) return false;
        // Sable stores blocks in a remote plot. Check reach in the player's world coordinates.
        var point = body.logicalPose().transformPosition(new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        double range = player.blockInteractionRange() + 4;
        return player.getEyePosition().distanceToSqr(point.x, point.y, point.z) <= range * range;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
