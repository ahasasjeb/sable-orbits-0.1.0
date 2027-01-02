package lvjia.nadir.mixin;

import lvjia.nadir.world.SurfaceFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sable already converts ordinary signs to world space. For the two supported
 * sign families, compose that rigid-body transform with the local chart too.
 * Run after Sable's overwrite of isFacingFrontText. */
@Mixin(value=SignBlockEntity.class,priority=800)
abstract class PlanetSignTextMixin {
    @Inject(method="isFacingFrontText",at=@At("HEAD"),cancellable=true)
    private void localText(Player player,CallbackInfoReturnable<Boolean> out) {
        var sign=(SignBlockEntity)(Object)this;
        var state=sign.getBlockState();
        if (!(state.getBlock() instanceof StandingSignBlock || state.getBlock() instanceof WallSignBlock)) return;
        var level=sign.getLevel();
        if(level==null) return;
        var p=sign.getBlockPos();
        var f=SurfaceFrame.at(level,p);
        if(f==SurfaceFrame.TOP) return;
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(level,p);
        if(body==null) return;
        var block=(SignBlock)state.getBlock();
        var c=block.getSignHitboxCenterPosition(state);
        var hit=f.rotate(c.x-.5,c.y-.5,c.z-.5).add(Vec3.atCenterOf(p));
        var center=body.logicalPose().transformPosition(new Vector3d(hit.x,hit.y,hit.z));
        var yaw=Math.toRadians(block.getYRotationDegrees(state));
        var n=f.rotate(-Math.sin(yaw),0,Math.cos(yaw));
        var normal=body.logicalPose().transformNormal(new Vector3d(n.x,n.y,n.z));
        var pos=player.position();
        out.setReturnValue(normal.dot(pos.x-center.x,pos.y-center.y,pos.z-center.z)>0);
    }
}
