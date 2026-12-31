package lvjia.nadir.mixin;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import lvjia.nadir.Nadir;
import lvjia.nadir.universe.Celestial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Natural bodies only need their Sable plots. Requesting vanilla collision
 * chunks around every distant orbit generates thousands of empty columns.
 * Ships, satellites and their occupants still need normal chunk tickets.
 */
@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
abstract class OrbitChunkTicketsMixin {
    @Redirect(method = "update", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;isRemoved()Z"))
    private boolean skipEmptyOrbitColumns(ServerSubLevel body) {
        if (body.isRemoved()) return true;
        var level = body.getLevel();
        if (!Nadir.isSpace(level)) return false;
        var type = Nadir.system(level, SubLevelContainer.getContainer(level)).typeOf(body);
        return type != null && type != Celestial.SATELLITE;
    }
}
