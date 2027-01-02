package lvjia.nadir.client.rail;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartTrack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

/** Plot-space presentation. Sable's dispatcher already applies the rotating plot's render pose. */
public final class MinecartView {
    private MinecartView() {}

    private static final Quaterniond[] BASES = new Quaterniond[SurfaceFrame.values().length];
    static {
        for (var f : SurfaceFrame.values()) {
            var m = new Matrix3d().setColumn(0, new Vector3d(f.east.step()))
                    .setColumn(1, new Vector3d(f.up.step())).setColumn(2, new Vector3d(f.south.step()));
            BASES[f.ordinal()] = new Quaterniond().setFromNormalized(m);
        }
    }
    public static Quaterniondc basis(SurfaceFrame frame) { return BASES[frame.ordinal()]; }

    /** The passenger lives in the physical scene; the cart and its actual rail live in the plot.
     * If the empty physical section has no mesh, the known, compiled rail is the local backing.
     * Never bypass renderer distance/frustum, approve a derailed cart, or trust an unknown section. */
    public static boolean hasCompiledSeat(AbstractClientPlayer p) {
        if (!(p.getVehicle() instanceof AbstractMinecart cart) || !cart.hasPassenger(p) || cart.isRemoved()) return false;
        var rail = PlanetCartTrack.at(cart, cart.position());
        if (rail == null || !(Sable.HELPER.getContaining(cart) instanceof ClientSubLevel host) || host.isRemoved()) return false;
        var mesh = host.getRenderData();
        var pos = rail.pos(); // at() read an actual loaded rail, not just its presumed vertical.
        return mesh != null && mesh.isSectionCompiled(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    public record Pose(SurfaceFrame face, Vec3 shift, float yaw, float bank) {}

    public static Pose sample(AbstractMinecart cart, double x, double y, double z, float partial, float cartYaw) {
        var face = PlanetCartTrack.frame(cart);
        if (face == null || face == SurfaceFrame.TOP) return null;
        var interpolated = new Vec3(x,y,z);
        var track = PlanetCartTrack.at(cart, interpolated);
        if (track == null || track.frame() != face) {
            // Off track. Keep the cart upright on its own face without inventing a rail below it.
            return new Pose(face, Vec3.ZERO, 180-cartYaw, -Mth.lerp(partial, cart.xRotO, cart.getXRot()));
        }
        var center = track.projection(interpolated);
        var tangent = track.tangent();
        // Use both bogies, not just the rail under the midpoint: this eases into a bend or a grade.
        var front = bogie(cart, track, center, tangent, .3);
        var rear = bogie(cart, track, center, tangent, -.3);
        var axis = PlanetCartTrack.toLocal(face, front.subtract(rear));
        var shift = center.subtract(interpolated);
        double suspension = PlanetCartTrack.toLocal(face, front.add(rear).scale(.5).subtract(center)).y;
        shift = shift.add(face.rotate(0,suspension,0));
        if (axis.lengthSqr() < 1e-12) axis = PlanetCartTrack.toLocal(face, tangent);
        return aligned(face,shift,axis,cartYaw);
    }

    static Pose aligned(SurfaceFrame face,Vec3 shift,Vec3 axis,float cartYaw) {
        float yaw = (float) Math.toDegrees(Math.atan2(-axis.z, -axis.x));
        float bank = (float) Math.toDegrees(Math.atan2(axis.y, axis.horizontalDistance()));
        // The same line has two directions. Keep asymmetrical payloads facing the same end as
        // the server (including a stopped cart or a reversal); never spin 180 at a port change.
        if (Math.abs(Mth.wrapDegrees(yaw-cartYaw)) > 90) { yaw += 180; bank = -bank; }
        return new Pose(face, shift, 180-yaw, bank);
    }

    private static Vec3 bogie(AbstractMinecart cart, PlanetCartTrack rail, Vec3 center, Vec3 tangent, double distance) {
        var sample = center.add(tangent.scale(distance));
        var next = PlanetCartTrack.at(cart,sample);
        return next != null && next.frame() == rail.frame() ? next.projection(sample) : sample;
    }
}
