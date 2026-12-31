package lvjia.nadir.mixin;

import lvjia.nadir.world.PlanetDaylight;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import lvjia.nadir.world.PlanetAtlas;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelReader.class)
interface PlanetLightMixin {
    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void movingBiome(BlockPos pos, CallbackInfoReturnable<Holder<Biome>> result) {
        if (!((Object) this instanceof Level level)) return;
        var surface = PlanetAtlas.near(level, pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        if (surface == null) return;
        var anchor = surface.body().getPlot().getCenterBlock();
        var p = surface.local();
        var at = BlockPos.containing(anchor.getX() + .5 + p.x, anchor.getY() + .5 + p.y, anchor.getZ() + .5 + p.z);
        result.setReturnValue(level.getBiomeManager().getBiome(at));
    }

    @Redirect(method = "getMaxLocalRawBrightness(Lnet/minecraft/core/BlockPos;)I",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getSkyDarken()I"))
    private int faceLight(LevelReader level, BlockPos pos) {
        return PlanetDaylight.skyDarken(level, pos);
    }
}
