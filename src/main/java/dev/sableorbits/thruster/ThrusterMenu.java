package dev.sableorbits.thruster;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

import java.util.function.IntSupplier;

final class ThrusterMenu extends AbstractContainerMenu {
    static final int ADVANCED = 103;
    final DataSlot advanced, low, high;
    static final int CENTER = 101;
    static final int LOCAL = 102;
    private final ThrusterEntity engine;
    final DataSlot throttle;
    final DataSlot local;
    final DataSlot creative;
    final DataSlot lava;
    final DataSlot rpm;
    final DataSlot output;

    ThrusterMenu(int id, Inventory inventory) {
        this(id, (ThrusterEntity) null);
    }

    ThrusterMenu(int id, ThrusterEntity engine) {
        super(Thrusters.MENU.get(), id);
        this.engine = engine;
        if (engine != null) engine.identify();
        advanced = field(() -> engine.advanced ? 1 : 0);
        low = field(() -> engine.serial & 65535);
        high = field(() -> engine.serial >>> 16);
        throttle = field(() -> engine.throttle());
        local = field(() -> engine.local() ? 1 : 0);
        creative = field(() -> engine.creative() ? 1 : 0);
        lava = field(() -> engine.tank.getFluidAmount());
        rpm = field(() -> Math.round(engine.getSpeed()));
        output = field(() -> engine.output());
    }

    private DataSlot field(IntSupplier getter) {
        if (engine == null) return addDataSlot(DataSlot.standalone());
        return addDataSlot(new DataSlot() {
            @Override public int get() { return getter.getAsInt(); }
            @Override public void set(int value) {}
        });
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (engine == null || !stillValid(player) || !player.mayBuild()) return false;
        if (button == ADVANCED) {
            engine.advanced = !engine.advanced;
            engine.configure(0, engine.local());
            engine.setChanged();
        } else if (button >= 0 && button <= 100) {
            engine.configure(button, engine.local());
        } else if (button == CENTER || button == LOCAL) {
            engine.setLocal(button == LOCAL);
        } else {
            return false;
        }
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        return engine == null || !engine.isRemoved() && engine.getLevel() == player.level()
                && player.canInteractWithBlock(engine.getBlockPos(), 4);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
