package lvjia.nadir.mixin.rail;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartScope;
import lvjia.nadir.world.rail.RailChart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only MinecartItem's original dispenser behavior, not DispenserBlock or item ejection globally. */
@Mixin(targets = "net.minecraft.world.item.MinecartItem$1")
abstract class PlanetCartDispenserMixin {
    @ModifyExpressionValue(method = "execute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos outlet(BlockPos p, @Local(argsOnly = true) BlockSource source, @Local(argsOnly = true) ItemStack stack,
                            @Share("outlet") LocalRef<RailChart> chart) {
        var selected = PlanetCartScope.stockItem(stack) ? RailChart.at(source.level(), p) : RailChart.FLAT;
        if (selected.center() != null) {
            var level=source.level();
            var outlet=level.getBlockState(p);
            if (!PlanetCartScope.stockRail(outlet)) {
                // A mod rail in the direct outlet uses its existing dispenser path.
                // For an air outlet, prefer a compatible local stock rail; if absent,
                // preserve the old world-Y search for a third-party rail underneath.
                if (!outlet.isAir()) selected=RailChart.FLAT;
                else {
                    var lower=p.relative(selected.frame().down);
                    if (!selected.contains(lower) || !PlanetCartScope.stockRail(level.getBlockState(lower))) {
                        var oldLower=level.getBlockState(p.below());
                        if (oldLower.is(BlockTags.RAILS) && !PlanetCartScope.stockRail(oldLower)) selected=RailChart.FLAT;
                    }
                }
            }
        }
        chart.set(selected);
        return p;
    }

    @WrapOperation(method = "execute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos lowerTrack(BlockPos air, Operation<BlockPos> original, @Local(argsOnly = true) BlockSource source,
                                @Share("outlet") LocalRef<RailChart> ref) {
        var chart=ref.get();
        if (chart.center()==null) return original.call(air);
        var q=air.relative(chart.frame().down);
        // This branch is entered only for an empty outlet. Keep vanilla's ordinary
        // item ejection when the track candidate belongs to a perpendicular face.
        return chart.contains(q) && (chart.frame() == SurfaceFrame.TOP || PlanetCartScope.stockRail(source.level().getBlockState(q))) ? q : air;
    }

    @ModifyExpressionValue(method = "execute", at = @At(value = "FIELD",
            target = "Lnet/minecraft/core/Direction;DOWN:Lnet/minecraft/core/Direction;"))
    private Direction lowerOutlet(Direction down, @Share("outlet") LocalRef<RailChart> chart) {
        return chart.get().frame().toPlot(down);
    }

    @WrapOperation(method = "execute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;createMinecart(Lnet/minecraft/server/level/ServerLevel;DDDLnet/minecraft/world/entity/vehicle/AbstractMinecart$Type;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/entity/vehicle/AbstractMinecart;"))
    private AbstractMinecart spawn(ServerLevel level, double x, double y, double z, AbstractMinecart.Type type,
                                   ItemStack stack, Player owner, Operation<AbstractMinecart> original,
                                   @Local(argsOnly=true) BlockSource source, @Share("outlet") LocalRef<RailChart> chart) {
        var f=chart.get().frame();
        if (f!=SurfaceFrame.TOP) {
            Vec3 center=source.center();
            var nozzle=source.state().getValue(DispenserBlock.FACING); // physical, six-way
            var d=f.toLocal(nozzle);
            // Vanilla already chose 0.1/0.6 (direct) or -0.9/-0.4 (track under air).
            // The 1.125 reach belongs only on tangent axes, not on face-local Y.
            double rise=y-Math.floor(center.y)-nozzle.getStepY();
            var p=center.add(f.rotate(d.getStepX()*1.125,d.getStepY()+rise-.5,d.getStepZ()*1.125));
            x=p.x; y=p.y; z=p.z;
        }
        return original.call(level,x,y,z,type,stack,owner);
    }
}
