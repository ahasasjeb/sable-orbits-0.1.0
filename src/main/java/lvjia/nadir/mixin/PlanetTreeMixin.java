package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.tree.SurfaceTree;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TreeGrower.class)
abstract class PlanetTreeMixin {
    @Redirect(method = "growTree", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private BlockPos saplingSquare(BlockPos pos, int x, int y, int z, @Local(argsOnly = true) ServerLevel level) {
        return SurfaceFrame.at(level,pos).offset(pos,x,y,z);
    }

    @Inject(method = "isTwoByTwoSapling", at = @At("HEAD"), cancellable = true)
    private static void oneChart(BlockState state, BlockGetter level, BlockPos origin, int x, int z,
                                 CallbackInfoReturnable<Boolean> out) {
        if (!(level instanceof ServerLevel world) || !lvjia.nadir.world.PlanetaryWorld.isSurface(world)) return;
        var f = lvjia.nadir.world.PlanetAtlas.frame(world, origin);
        if (f == null) return;
        for (int dx=0; dx<=1; dx++) for (int dz=0; dz<=1; dz++)
            if (SurfaceFrame.at(level,f.offset(origin,x+dx,0,z+dz)) != f) { out.setReturnValue(false); return; }
    }

    @Redirect(method = "isTwoByTwoSapling", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private static BlockPos checkSquare(BlockPos pos, int x, int y, int z, @Local(argsOnly = true) BlockGetter level) {
        return SurfaceFrame.at(level,pos).offset(pos,x,y,z);
    }

    @ModifyArg(method = "hasFlowers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/LevelAccessor;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"), index = 0)
    private BlockPos flowerInMeadow(BlockPos p, @Local(argsOnly = true) LevelAccessor level, @Local(argsOnly = true) BlockPos root) {
        var f = SurfaceFrame.at(level, root);
        if (f == SurfaceFrame.TOP) return p;
        return f.offset(root, p.getX()-root.getX(), p.getY()-root.getY(), p.getZ()-root.getZ());
    }

    @WrapOperation(method = "growTree", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/feature/ConfiguredFeature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean plant(ConfiguredFeature<?,?> feature, WorldGenLevel level, ChunkGenerator chunks, RandomSource random,
                          BlockPos root, Operation<Boolean> original) {
        var f = SurfaceFrame.at(level,root);
        if (f == SurfaceFrame.TOP || !(level instanceof ServerLevel actual) || !SurfaceTree.supports(feature))
            return original.call(feature,level,chunks,random,root);
        return SurfaceTree.grow(actual,root,f,random,view -> original.call(feature,view,chunks,random,BlockPos.ZERO));
    }
}

/** Keep registry selection, grow-event, cancellation and small-plant restoration in vanilla. */
@Mixin(net.minecraft.world.level.block.MushroomBlock.class)
abstract class PlanetMushroomMixin {
    @WrapOperation(method = "growMushroom", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/feature/ConfiguredFeature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean giant(ConfiguredFeature<?,?> feature, WorldGenLevel level, ChunkGenerator chunks, RandomSource random,
                          BlockPos root, Operation<Boolean> original) {
        var f=SurfaceFrame.at(level,root);
        if(f==SurfaceFrame.TOP || !(level instanceof ServerLevel actual) || !SurfaceTree.supportsMushroom(feature))
            return original.call(feature,level,chunks,random,root);
        return SurfaceTree.grow(actual,root,f,random,chart->original.call(feature,chart,chunks,random,BlockPos.ZERO));
    }
}
