package dev.sableorbits.gravity;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

import java.util.function.IntSupplier;

final class GravityMenu extends AbstractContainerMenu {
    static final int POWER = 0, MODE = 1, SHRINK = 2, GROW = 3, WEAKER = 4, STRONGER = 5;
    final DataSlot low, high, enabled, mode, radius, strength, cells;
    private final GravityGenerator generator;

    GravityMenu(int id, Inventory inventory) { this(id, (GravityGenerator) null); }

    GravityMenu(int id, GravityGenerator generator) {
        super(GravityDevices.GENERATOR_MENU.get(), id);
        this.generator = generator;
        if (generator != null) generator.identify();
        low = field(() -> generator.serial & 65535);
        high = field(() -> generator.serial >>> 16);
        enabled = field(() -> generator.enabled ? 1 : 0);
        mode = field(() -> generator.mode.ordinal());
        radius = field(() -> generator.radius);
        strength = field(() -> generator.strength);
        cells = field(() -> generator.cells());
    }

    private DataSlot field(IntSupplier getter) {
        if (generator == null) return addDataSlot(DataSlot.standalone());
        return addDataSlot(new DataSlot() {
            @Override public int get() { return getter.getAsInt(); }
            @Override public void set(int value) {}
        });
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (generator == null || !player.mayBuild() || !stillValid(player)) return false;
        int r = radius.get(), g = strength.get();
        GravityGenerator.Mode next = generator.mode;
        boolean on = generator.enabled;
        switch (button) {
            case POWER -> on = !on;
            case MODE -> {
                var modes = GravityGenerator.Mode.values();
                next = modes[(mode.get() + 1) % modes.length];
            }
            case SHRINK -> r--;
            case GROW -> r++;
            case WEAKER -> g -= 25;
            case STRONGER -> g += 25;
            default -> { return false; }
        }
        generator.configure(on, next, r, g);
        return true;
    }

    @Override public boolean stillValid(Player player) {
        return generator == null || !generator.isRemoved() && generator.getLevel() == player.level()
                && player.canInteractWithBlock(generator.getBlockPos(), 4);
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
