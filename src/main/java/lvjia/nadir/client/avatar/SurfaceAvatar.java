package lvjia.nadir.client.avatar;

import com.mojang.blaze3d.vertex.PoseStack;
import lvjia.nadir.world.SurfaceWalker;
import lvjia.nadir.world.SurfaceFrame;
import lvjia.nadir.world.rail.PlanetCartTrack;
import lvjia.nadir.client.rail.MinecartView;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Only scoped to a world draw. Inventory previews and other entities keep their own pose; nameplates stay camera-facing. */
public record SurfaceAvatar(AbstractClientPlayer player, Quaternionf orientation,
                            float headYaw, float headPitch, Vector3d shift) {
    // Minecraft renders a level on its render thread. Nested world draws restore their caller's state.
    private static SurfaceAvatar drawing;
    public static SurfaceAvatar swap(SurfaceAvatar pose) { var old = drawing; drawing = pose; return old; }
    public static SurfaceAvatar forEntity(LivingEntity entity) {
        return drawing != null && drawing.player == entity ? drawing : null;
    }

    public static SurfaceAvatar frame(AbstractClientPlayer p, float partial) {
        if (p.getVehicle() instanceof AbstractMinecart cart && p.isAlive() && !p.isSpectator()) {
            var face = PlanetCartTrack.frame(cart);
            if (face != null && face != SurfaceFrame.TOP) return seated(p,cart,face,partial);
        }
        var gait = PlayerSurfaceGait.of(p);
        if (gait.support == null || gait.support.isRemoved() || !p.isAlive() || p.isPassenger() || p.isSleeping() || p.isSpectator())
            return null;
        var body = new Quaterniond(gait.support.renderPose(partial).orientation()).mul(gait.stride.orientation(partial));
        var look = body.transformInverse(SurfaceWalker.interpolatedLook(p, partial));
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z)));
        double crouchOffset = p.isCrouching() ? -p.getScale() * 2F / 16F : 0;
        var up = body.transform(new Vector3d(0, 1, 0));
        // Vanilla coordinates denote the world-Y bottom of our spherical foot. Its contact
        // point lies along the surface normal. Also move vanilla crouch offset onto this axis.
        var shift = new Vector3d(0, 1, 0).sub(up).mul(SurfaceWalker.RADIUS - crouchOffset);
        return new SurfaceAvatar(p, new Quaternionf(body), yaw, pitch, shift);
    }

    /** Sable rotates a mounted player about the physical eye, not the feet. Add the rail
     * face inside that host transform and keep the same eye fixed for the seated model. */
    private static SurfaceAvatar seated(AbstractClientPlayer p, AbstractMinecart cart, SurfaceFrame face, float partial) {
        var basis = MinecartView.basis(face);
        var look = basis.transformInverse(SurfaceWalker.interpolatedLook(p,partial));
        double yaw = Math.hypot(look.x,look.z) > 1e-6 ? Math.atan2(-look.x,look.z) : Math.toRadians(cart.getYRot());
        float pitch = (float)-Math.toDegrees(Math.atan2(look.y,Math.hypot(look.x,look.z)));
        var oriented = new Quaterniond(basis).rotateY(-yaw);
        var shift = new Vector3d(0,1,0).sub(new Vector3d(face.up.step())).mul(p.getEyeHeight());
        return new SurfaceAvatar(p,new Quaternionf(oriented),0,pitch,shift);
    }

    public Vector3d offset(double x, double y, double z) {
        return new Quaterniond(orientation).transform(new Vector3d(x, y, z));
    }

    public void apply(PoseStack stack) {
        stack.translate(shift.x, shift.y, shift.z);
        stack.mulPose(orientation);
    }
}
