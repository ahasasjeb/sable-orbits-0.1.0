package lvjia.nadir.mixin;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.heat.SubLevelHeatMapManager;
import it.unimi.dsi.fastutil.objects.ObjectList;
import lvjia.nadir.world.PlanetaryWorld;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sable's breadth-first search removes the first element of an array list
 * for every voxel. Consume the same FIFO in batches on large planet plots. */
@Mixin(value = SubLevelHeatMapManager.class, remap = false)
abstract class PlanetConnectivityMixin {
    @Shadow @Final private ServerSubLevel subLevel;
    @Unique private int nadir$head;

    @Redirect(method = "step", require = 2, at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectList;getFirst()Ljava/lang/Object;"))
    private Object firstVoxel(ObjectList<BlockPos> queue) {
        return queue.get(nadir$head);
    }

    @Redirect(method = "step", require = 2, at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectList;removeFirst()Ljava/lang/Object;"))
    private Object takeVoxel(ObjectList<BlockPos> queue) {
        if (queue.size() < 4096 || !PlanetaryWorld.isSurface(subLevel.getLevel())) return queue.removeFirst();
        var first = queue.set(nadir$head++, null);
        if (nadir$head == 4096) {
            queue.removeElements(0, nadir$head);
            nadir$head = 0;
        }
        return first;
    }

    @Inject(method = "rebuildHeatmapFrom", at = @At("HEAD"))
    private void resetQueue(CallbackInfo ci) {
        nadir$head = 0;
    }
}
