package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartScope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecartItem.class)
abstract class PlanetCartItemMixin {
    @WrapOperation(method="useOn",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos surfacePlacementSupport(BlockPos rail,Operation<BlockPos> original,@Local(argsOnly=true) UseOnContext context) {
        if (!PlanetCartScope.stockItem(context.getItemInHand()) || !PlanetCartScope.stockRail(context.getLevel().getBlockState(rail))) return original.call(rail);
        var frame=PlanetAtlas.frame(context.getLevel(),rail);
        return frame==null || frame==SurfaceFrame.TOP?original.call(rail):rail.relative(frame.down);
    }
    @WrapOperation(method="useOn",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/vehicle/AbstractMinecart;createMinecart(Lnet/minecraft/server/level/ServerLevel;DDDLnet/minecraft/world/entity/vehicle/AbstractMinecart$Type;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/entity/vehicle/AbstractMinecart;"))
    private AbstractMinecart surfaceAxle(ServerLevel level,double x,double y,double z,AbstractMinecart.Type type,ItemStack stack,
                                          Player owner,Operation<AbstractMinecart> original) {
        BlockPos cell=BlockPos.containing(x,y,z);
        var f=PlanetCartScope.stockItem(stack) && PlanetCartScope.stockRail(level.getBlockState(cell))?PlanetAtlas.frame(level,cell):null;
        if(f!=null && f!=SurfaceFrame.TOP) {
            var axle=Vec3.atCenterOf(cell).add(f.rotate(0,y-cell.getY()-.5,0));
            x=axle.x; y=axle.y; z=axle.z;
        }
        return original.call(level,x,y,z,type,stack,owner);
    }
}
