package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetaryWorld;
import lvjia.nadir.world.motion.SurfaceThrows;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlanetPlayerDropMixin {
    @Inject(method="drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;", at=@At("RETURN"))
    private void nadir$surfaceDrop(ItemStack stack, boolean scatter, boolean recordOwner, CallbackInfoReturnable<ItemEntity> result) {
        var player=(Player)(Object)this;
        if (PlanetaryWorld.isSurface(player.level())) SurfaceThrows.drop(result.getReturnValue(),player,scatter);
    }
}
