package lvjia.nadir.world.motion;

import lvjia.nadir.gravity.GravityFields;
import lvjia.nadir.world.PlanetAtlas;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.SurfaceWalker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.tags.FluidTags;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.water_occlusion.WaterOcclusionContainer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.Vec3;

/** A fishing float still uses vanilla bite times, loot, open-water rules and rod durability.
 * Its water cell lives in a moving plot; vanilla's horizontal fishing surface is a local one. */
public record SurfaceFloat(PlanetAtlas ground, SurfaceFrame axes, BlockPos cell, Vec3 fractions,
                           Vec3 carry, Vec3 east, Vec3 up, Vec3 south) {
    /** Only suppress the generic planet impulse when this particular float actually used its own frame. */
    public interface Handled { boolean nadir$usingFloatFrame(); }

    public static SurfaceFloat at(FishingHook bobber) {
        var ground = PlanetAtlas.near(bobber);
        if (ground == null || GravityFields.active(bobber)) return null;
        var pose = ground.body().logicalPose();
        var local = pose.transformPositionInverse(bobber.position());
        var cell = BlockPos.containing(local);
        // The bobber can fly past the bounds before it leaves the planet's gravity range.
        // Use the body/face already resolved from its physical location, never a new world chunk.
        var anchor = ground.body().getPlot().getCenterBlock();
        var frame = SurfaceFrame.at(cell.getX()-anchor.getX(),cell.getY()-anchor.getY(),cell.getZ()-anchor.getZ());
        var offset = local.subtract(Vec3.atCenterOf(cell));
        var e = axis(frame.east); var u = axis(frame.up); var s = axis(frame.south);
        var fractions = new Vec3(.5+offset.dot(e),.5+offset.dot(u),.5+offset.dot(s));
        // FishingHook uses Entity.move(), unlike a thrown snowball's raw position step.
        // Sable displaces a tracked float with its body itself. A velocity of zero then
        // means rest in the pool, not rest in the physical world: adding carry a second
        // time steadily slides the float into the bank and vetoes open-water catches.
        var support=Sable.HELPER.getTrackingOrVehicleSubLevel(bobber);
        if(support!=null && support!=ground.body()) return null;
        var carry=support==ground.body()?Vec3.ZERO:SurfaceThrows.carry(ground.body(),bobber.position());
        var sample=new SurfaceFloat(ground,frame,cell,fractions,carry,
                pose.transformNormal(e),pose.transformNormal(u),pose.transformNormal(s));
        // A player can also build a stationary pond in the physical world beside a planet.
        // If only that pond contains water, keep vanilla's world-Y float there.
        return bobber.level().getFluidState(bobber.blockPosition()).is(FluidTags.WATER)
                && !sample.fluid(bobber).is(FluidTags.WATER) ? null : sample;
    }
    private LevelChunk loaded(BlockPos pos) {
        var plot=ground.body().getPlot(); var chunk=plot.getChunk(plot.toLocal(new ChunkPos(pos)));
        return chunk==null || chunk.isOutsideBuildHeight(pos) ? null : chunk;
    }
    public FluidState fluid(FishingHook hook) {
        var chunk=loaded(cell);
        if(chunk==null)return Fluids.EMPTY.defaultFluidState();
        var fluid=chunk.getFluidState(cell);
        if(fluid.isEmpty())return fluid;
        var dry=WaterOcclusionContainer.getContainer(hook.level());
        return dry!=null && dry.isOccluded(hook.getBoundingBox().getCenter()) ? Fluids.EMPTY.defaultFluidState() : fluid;
    }
    public BlockState block(BlockPos pos) {
        var chunk=loaded(pos);
        return chunk==null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }
    private static Vec3 axis(Direction d) { return Vec3.atLowerCornerOf(d.getNormal()); }
    public static void cast(FishingHook hook, Player owner) {
        var surface = SurfaceWalker.surface(owner);
        if (surface == null) return;
        var pose=surface.body().logicalPose();
        var n=surface.worldUp(); var up=new Vec3(n.x,n.y,n.z);
        var dir=Vec3.directionFromRotation(owner.getXRot(),owner.getYRot()).normalize();
        var tangent=dir.subtract(up.scale(dir.dot(up)));
        if (tangent.lengthSqr()<1e-9) {
            var frame=SurfaceFrame.at((int)Math.round(surface.local().x),(int)Math.round(surface.local().y),(int)Math.round(surface.local().z));
            var fallback=pose.transformNormal(axis(frame.south));
            tangent=fallback.subtract(up.scale(fallback.dot(up)));
        }
        tangent=tangent.normalize();
        double slope=Math.clamp(dir.dot(up)/Math.max(1e-8,dir.subtract(up.scale(dir.dot(up))).length()),-5,5);
        var frame=SurfaceFrame.at((int)Math.round(surface.local().x),(int)Math.round(surface.local().y),(int)Math.round(surface.local().z));
        var east=pose.transformNormal(axis(frame.east)); east=east.subtract(up.scale(east.dot(up))).normalize();
        var south=east.cross(up);
        // Same length, clamp and component noise as vanilla; sample in the cast plane,
        // not world Y (a cast level with a side face can point vertically in world space).
        var initial=tangent.add(up.scale(slope));
        double scale=.6/initial.length();
        var localNoise=hook.getRandom();
        var v=east.scale(initial.dot(east)*(scale+localNoise.triangle(.5,.0103365)))
                .add(up.scale(slope*(scale+localNoise.triangle(.5,.0103365))))
                .add(south.scale(initial.dot(south)*(scale+localNoise.triangle(.5,.0103365))));
        var release=owner.getEyePosition().add(tangent.scale(.3));
        hook.setPos(release);
        hook.setDeltaMovement(v.add(SurfaceThrows.carry(surface.body(),release)));
        hook.setYRot((float)Math.toDegrees(Math.atan2(v.x,v.z)));
        hook.setXRot((float)Math.toDegrees(Math.atan2(v.y,v.horizontalDistance())));
        hook.xRotO=hook.getXRot(); hook.yRotO=hook.getYRot();
    }
    public BlockPos cellOffset(int x,int y,int z) {
        return cell.relative(axes.east,x).relative(axes.up,y).relative(axes.south,z);
    }
    public Vec3 vector(double x,double y,double z) { return east.scale(x).add(up.scale(y)).add(south.scale(z)); }
    public Vec3 spread(double dx,double dy,double dz) {
        var a=east.scale(dx); var b=up.scale(dy); var c=south.scale(dz);
        // Vanilla transmits axis-aligned standard deviations, not a covariance matrix.
        return new Vec3(Math.sqrt(a.x*a.x+b.x*b.x+c.x*c.x),Math.sqrt(a.y*a.y+b.y*b.y+c.y*c.y),
                Math.sqrt(a.z*a.z+b.z*b.z+c.z*c.z));
    }
    public Vec3 physical(double x,double y,double z) {
        return ground.body().logicalPose().transformPosition(Vec3.atCenterOf(cell)).add(vector(x-.5,y-.5,z-.5));
    }
    public Vec3 drag(Vec3 v,double along,double normal) {
        var r=v.subtract(carry);
        return carry.add(r.scale(along)).add(up.scale(r.dot(up)*(normal-along)));
    }
    public Vec3 withNormal(Vec3 v,double speed) { return v.add(up.scale(speed-v.subtract(carry).dot(up))); }
}
