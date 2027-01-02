package lvjia.nadir.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.motion.SurfaceFloat;
import lvjia.nadir.world.motion.SurfaceThrows;
import lvjia.nadir.universe.OrbitalSpace;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingHook.class)
abstract class SpaceHookMixin extends Projectile implements SurfaceFloat.Handled {
    private SpaceHookMixin(EntityType<? extends Projectile> type, Level level) { super(type,level); }
    @Unique private SurfaceFloat nadir$water;
    @Override public boolean nadir$usingFloatFrame() { return nadir$water!=null; }

    @Inject(method="<init>(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;II)V",at=@At("RETURN"))
    private void nadir$cast(Player owner,Level level,int luck,int lure,CallbackInfo ci) {
        SurfaceFloat.cast((FishingHook)(Object)this,owner);
    }
    @Inject(method="tick",at=@At("HEAD"))
    private void nadir$waterFrame(CallbackInfo ci) { nadir$water=SurfaceFloat.at((FishingHook)(Object)this); }

    @ModifyExpressionValue(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;blockPosition()Lnet/minecraft/core/BlockPos;"))
    private BlockPos nadir$waterCell(BlockPos original) {
        return nadir$water==null ? original : nadir$water.cell();
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState nadir$pool(Level level,BlockPos pos,Operation<FluidState> vanilla) {
        return nadir$water==null ? vanilla.call(level,pos) : nadir$water.fluid((FishingHook)(Object)this);
    }
    // Vanilla compares getY()+velocity.y with cellY+fluidHeight. Express that predicted height
    // along the plot's outward water normal, including only the motion relative to the water.
    @ModifyExpressionValue(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;getY()D"))
    private double nadir$predictedHeight(double original) {
        var f=nadir$water; if(f==null) return original;
        var v=getDeltaMovement();
        return f.cell().getY()+f.fractions().y+v.subtract(f.carry()).dot(f.up())-v.y;
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 nadir$waterEntry(Vec3 v,double x,double y,double z,Operation<Vec3> vanilla) {
        return nadir$water==null ? vanilla.call(v,x,y,z) : nadir$water.drag(v,x,y);
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;setDeltaMovement(DDD)V"))
    private void nadir$bob(FishingHook hook,double x,double y,double z,Operation<Void> vanilla) {
        var f=nadir$water; if(f==null) { vanilla.call(hook,x,y,z); return; }
        var v=getDeltaMovement();
        setDeltaMovement(f.drag(v,.9,1).add(f.up().scale(y-v.y)));
    }
    @ModifyConstant(method="tick",constant=@Constant(doubleValue=-.03))
    private double nadir$gravity(double y) {
        return nadir$water==null ? GravityFields.apply(this,y) : isNoGravity() ? 0 : y*nadir$water.ground().gravity();
    }
    // The nibble pushes into the face of the actual water; in dry air the free cast
    // instead feels PlanetAtlas's *smooth* gravity across the edges of cube faces.
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;",ordinal=0))
    private Vec3 nadir$nibble(Vec3 v,double x,double y,double z,Operation<Vec3> vanilla) {
        return nadir$water==null ? vanilla.call(v,x,y,z) : v.add(nadir$water.up().scale(y));
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;",ordinal=1))
    private Vec3 nadir$airGravity(Vec3 v,double x,double y,double z,Operation<Vec3> vanilla) {
        var f=nadir$water; if(f==null) return vanilla.call(v,x,y,z);
        var n=f.ground().worldUp();
        return v.add(y*n.x,y*n.y,y*n.z);
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;scale(D)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 nadir$relativeDrag(Vec3 v,double scale,Operation<Vec3> vanilla) {
        var f=nadir$water;
        return f==null ? vanilla.call(v,GravityFields.vacuum(this)?1:scale) : f.drag(v,scale,scale);
    }
    @WrapOperation(method="onSyncedDataUpdated",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;setDeltaMovement(DDD)V"))
    private void nadir$bite(FishingHook hook,double x,double y,double z,Operation<Void> vanilla) {
        var f=SurfaceFloat.at(hook);
        if(f==null) vanilla.call(hook,x,y,z); else hook.setDeltaMovement(f.withNormal(hook.getDeltaMovement(),y));
    }

    @WrapOperation(method="calculateOpenWater",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
    private BlockPos nadir$waterLayers(BlockPos cell,int x,int y,int z,Operation<BlockPos> vanilla) {
        return nadir$water==null ? vanilla.call(cell,x,y,z) : nadir$water.cellOffset(x,y,z);
    }
    @WrapOperation(method="getOpenWaterTypeForBlock",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState nadir$waterBlock(Level level,BlockPos pos,Operation<BlockState> vanilla) {
        return nadir$water==null ? vanilla.call(level,pos) : nadir$water.block(pos);
    }
    @WrapOperation(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;above()Lnet/minecraft/core/BlockPos;"))
    private BlockPos nadir$rain(BlockPos cell,Operation<BlockPos> vanilla) {
        return nadir$water==null ? vanilla.call(cell) : cell.relative(nadir$water.axes().up);
    }

    @WrapOperation(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;canSeeSky(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean nadir$sky(Level level,BlockPos at,Operation<Boolean> vanilla) {
        var f=nadir$water; if(f==null) return vanilla.call(level,at);
        var n=f.axes().up; var b=f.ground().body().getPlot().getBoundingBox();
        int max=n.getAxisDirection().getStep()>0?n.getAxis().choose(b.maxX(),b.maxY(),b.maxZ()):-n.getAxis().choose(b.minX(),b.minY(),b.minZ());
        var p=at.mutable(); for(int i=max-at.get(n.getAxis())*n.getAxisDirection().getStep();i>=0;i--,p.move(n)) {
            if(!level.hasChunkAt(p) || level.getBlockState(p).getLightBlock(level,p)>0) return false;
        }
        return true;
    }
    @WrapOperation(method="retrieve",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/item/ItemEntity;setDeltaMovement(DDD)V"))
    private void nadir$reelLoot(ItemEntity item,double x,double y,double z,Operation<Void> vanilla) {
        var f=SurfaceFloat.at((FishingHook)(Object)this);var angler=getOwner();
        if(f==null || angler==null) { vanilla.call(item,x,y,z); return; }
        // The pull towards the player already uses physical coordinates. Only vanilla's extra lift rotates.
        double dy=(angler.getY()-getY())*.1;
        item.setDeltaMovement(new Vec3(x,dy,z).add(f.up().scale(y-dy)));
        ((SurfaceThrows.Drop)item).nadir$markSurfaceRelease();
        OrbitalSpace.setOffset(item,OrbitalSpace.offset(this));
    }

    // The vanilla splash sampler operates in a horizontal plane. Its temporary sampling
    // coordinates are relative to the current cell, never published as entity coordinates.
    @ModifyExpressionValue(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;getX()D"))
    private double nadir$effectX(double x) { return nadir$water==null ? x : nadir$water.fractions().x; }
    @ModifyExpressionValue(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;getY()D"))
    private double nadir$effectY(double y) { return nadir$water==null ? y : nadir$water.fractions().y; }
    @ModifyExpressionValue(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/FishingHook;getZ()D"))
    private double nadir$effectZ(double z) { return nadir$water==null ? z : nadir$water.fractions().z; }
    @WrapOperation(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState nadir$effectBlock(ServerLevel level,BlockPos cell,Operation<BlockState> vanilla) {
        return nadir$water==null ? vanilla.call(level,cell) : nadir$water.block(nadir$water.cellOffset(cell.getX(),cell.getY(),cell.getZ()));
    }
    @WrapOperation(method="catchingFish",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int nadir$splash(ServerLevel level,ParticleOptions effect,double x,double y,double z,int count,
                             double dx,double dy,double dz,double speed,Operation<Integer> vanilla) {
        var f=nadir$water;
        if(f!=null) {
            var pos=f.physical(x,y,z); x=pos.x; y=pos.y; z=pos.z;
            // count==0 is a directed particle; otherwise these are symmetric spread widths.
            var v=count==0?f.vector(dx,dy,dz):f.spread(dx,dy,dz); dx=v.x; dy=v.y; dz=v.z;
        }
        return vanilla.call(level,effect,x,y,z,count,dx,dy,dz,speed);
    }
}
