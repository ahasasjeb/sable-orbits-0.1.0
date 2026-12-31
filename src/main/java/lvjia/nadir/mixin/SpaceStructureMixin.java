package lvjia.nadir.mixin;

import lvjia.nadir.Nadir;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(StructureTemplate.class)
abstract class SpaceStructureMixin {
    // Templates can omit finalization. Have vanilla record STRUCTURE on their mobs.
    @ModifyVariable(method = "addEntitiesToWorld", at = @At("HEAD"), argsOnly = true)
    private StructurePlaceSettings finalizeSpaceMobs(StructurePlaceSettings settings, ServerLevelAccessor level,
                                                      BlockPos origin, StructurePlaceSettings original) {
        // Client previews such as Ponder implement ServerLevelAccessor but throw on getLevel().
        if (!(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) return settings;
        if (settings.shouldFinalizeEntities()) return settings;
        return level.getLevel().dimension().location().equals(Nadir.SPACE) ? settings.copy().setFinalizeEntities(true) : settings;
    }
}
