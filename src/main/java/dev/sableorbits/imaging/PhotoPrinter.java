package dev.sableorbits.imaging;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.satellite.Satellite;
import dev.sableorbits.satellite.UserSatellites;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class PhotoPrinter extends Block {
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SableOrbits.ID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(SableOrbits.ID);
    public static final DeferredBlock<PhotoPrinter> BLOCK = BLOCKS.register("photo_printer", PhotoPrinter::new);

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(BLOCK);
        PhotoPrint.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
    }

    private PhotoPrinter() {
        super(Properties.of().strength(3, 6).sound(SoundType.METAL));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (level instanceof ServerLevel server) {
            var print = latest(server, pos);
            if (print == null) {
                player.displayClientMessage(Component.translatable("photo.empty"), true);
            } else {
                var item = PhotoPrint.item(print);
                if (!player.addItem(item)) popResource(server, pos.above(), item);
                server.playSound(null, pos, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1, 1);
                player.displayClientMessage(Component.translatable("photo.printed", print.getInt("id")), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static CompoundTag latest(ServerLevel level, BlockPos pos) {
        var space = level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, SableOrbits.SPACE));
        if (space == null) return null;
        var natural = Satellite.get(space);
        var users = UserSatellites.get(space);
        if (level == space && Sable.HELPER.getContaining(space, pos) instanceof ServerSubLevel body) {
            var id = body.getUniqueId();
            var local = id.equals(natural.id()) ? natural : users.craft.get(id);
            if (local != null) return local.camera.printable();
        }
        CompoundTag newest = natural.camera.printable();
        for (var craft : users.craft.values()) {
            var shot = craft.camera.printable();
            if (shot != null && (newest == null || shot.getLong("tick") > newest.getLong("tick"))) newest = shot;
        }
        return newest;
    }
}
