package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BigDripleafStemBlock.class)
interface PlanetDripleafStemAccess {
    @Invoker("place") static boolean sableOrbits$place(LevelAccessor level,BlockPos pos,FluidState fluid,Direction heading) {
        throw new AssertionError();
    }
}

@Mixin(BigDripleafBlock.class)
abstract class PlanetDripleafMixin {
    @Shadow protected static boolean canPlaceAt(LevelHeightAccessor level, BlockPos p, BlockState state) { throw new AssertionError(); }
    @Shadow protected static boolean place(LevelAccessor level,BlockPos p,FluidState fluid,Direction direction) { throw new AssertionError(); }
    @Inject(method="placeWithRandomHeight",at=@At("HEAD"),cancellable=true)
    private static void stemRow(LevelAccessor level, RandomSource random, BlockPos root, Direction heading, CallbackInfo ci) {
        var f=SurfaceFrame.at(level,root);
        if(f==SurfaceFrame.TOP) return;
        // Vanilla counts mutable Y, which is constant along a side face. Count
        // actual cells instead and retain the same native placement helpers.
        int height=0, requested=random.nextIntBetweenInclusive(2,5);
        for (;height<requested;height++){
            var p=root.relative(f.up,height);
            if (!canPlaceAt(level,p,level.getBlockState(p))) break;
        }
        for (int i=0;i<height;i++) {
            var p=root.relative(f.up,i);
            if(i+1==height) place(level,p,level.getFluidState(p),heading);
            else PlanetDripleafStemAccess.sableOrbits$place(level,p,level.getFluidState(p),heading);
        }
        ci.cancel();
    }
    @Redirect(method="getStateForPlacement",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos previous(BlockPos p,@Local(argsOnly=true) BlockPlaceContext ctx){return p.relative(SurfaceFrame.at(ctx.getLevel(),p).down);}
}

@Mixin({BigDripleafBlock.class,BigDripleafStemBlock.class})
abstract class PlanetDripleafGrowthMixin {
    @Redirect(method="isValidBonemealTarget",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos target(BlockPos p,@Local(argsOnly=true) LevelReader level){return p.relative(SurfaceFrame.at(level,p).up);}
    @Redirect(method="performBonemeal",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos grow(BlockPos p,@Local(argsOnly=true) ServerLevel level){return p.relative(SurfaceFrame.at(level,p).up);}
}

@Mixin(BigDripleafStemBlock.class)
abstract class PlanetDripleafTipMixin {
    @Redirect(method="canSurvive",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos stem(BlockPos p,@Local(argsOnly=true) LevelReader level){return p.relative(SurfaceFrame.at(level,p).up);}
    @ModifyExpressionValue(method="isValidBonemealTarget",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction tip(Direction d,@Local(argsOnly=true) LevelReader l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).up;}
    @ModifyExpressionValue(method="performBonemeal",at=@At(value="FIELD",target="Lnet/minecraft/core/Direction;UP:Lnet/minecraft/core/Direction;"))
    private Direction grow(Direction d,@Local(argsOnly=true) ServerLevel l,@Local(argsOnly=true) BlockPos p){return SurfaceFrame.at(l,p).up;}
}
