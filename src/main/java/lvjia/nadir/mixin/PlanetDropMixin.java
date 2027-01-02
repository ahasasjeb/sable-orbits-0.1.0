package lvjia.nadir.mixin;

import lvjia.nadir.world.motion.SurfaceThrows;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemEntity.class)
abstract class PlanetDropMixin implements SurfaceThrows.Drop {
    @Unique private boolean nadir$surfaceRelease;
    @Override public void nadir$markSurfaceRelease() { nadir$surfaceRelease = true; }
    @Override public boolean nadir$consumeSurfaceRelease() {
        boolean marked = nadir$surfaceRelease;
        nadir$surfaceRelease = false;
        return marked;
    }
}
