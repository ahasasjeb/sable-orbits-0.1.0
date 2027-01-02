package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.SimpleBlockFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** A real two-cell plant. Redirect both writing AND checking the other half. */
@Mixin({DoublePlantBlock.class,TallSeagrassBlock.class,DoorBlock.class})
abstract class PlanetDoublePlaceMixin {
    @Redirect(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos upper(BlockPos p,@Local(argsOnly=true) BlockPlaceContext ctx) {
        return p.relative(SurfaceFrame.at(ctx.getLevel(),p).up);
    }
}

@Mixin({DoublePlantBlock.class, DoorBlock.class})
abstract class PlanetDoubleHeightMixin {
    @ModifyExpressionValue(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;getY()I"))
    private int upperInBuildRange(int y,@Local(argsOnly=true) BlockPlaceContext ctx) {
        var l=ctx.getLevel();var p=ctx.getClickedPos();var f=SurfaceFrame.at(l,p);
        if(f==SurfaceFrame.TOP)return y;
        return l.isOutsideBuildHeight(p.relative(f.up))?l.getMaxBuildHeight():l.getMinBuildHeight();
    }
    @Redirect(method="setPlacedBy",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos placeUpper(BlockPos p,@Local(argsOnly=true) Level level) {return p.relative(SurfaceFrame.at(level,p).up);}
}

@Mixin(DoublePlantBlock.class)
abstract class PlanetDoublePlantMixin {
    @Redirect(method="placeAt",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos growUpper(BlockPos p,@Local(argsOnly=true) LevelAccessor level) {return p.relative(SurfaceFrame.at(level,p).up);}
    @Redirect(method="preventDropFromBottomPart",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private static BlockPos lower(BlockPos p,@Local(argsOnly=true) Level level) {return p.relative(SurfaceFrame.at(level,p).down);}
}
@Mixin(TallGrassBlock.class)
abstract class PlanetGrassGrowMixin {
    @Redirect(method="performBonemeal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos growInto(BlockPos p,@Local(argsOnly=true) ServerLevel level) {return p.relative(SurfaceFrame.at(level,p).up);}
}


// Grass bonemeal and vanilla configured flower patches call this feature.
// Its clearance check must address the exact same cell as DoublePlantBlock.placeAt;
// otherwise the feature can overwrite an unrelated player's block on a wall.
@Mixin(SimpleBlockFeature.class)
abstract class PlanetFlowerFeatureMixin {
    @Redirect(method="place", at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos clearance(BlockPos origin, @Local(argsOnly=true) FeaturePlaceContext<?> ctx) {
        return origin.relative(SurfaceFrame.at(ctx.level(),origin).up);
    }
}
