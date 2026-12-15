package dev.sableorbits;

import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.joml.Vector3d;

public final class ThrusterEntity extends KineticBlockEntity implements BlockEntitySubLevelActor {
    static final int CAPACITY = 4000;
    static final int MAX_RPM = 128;
    static final int MAX_FORCE = 128;
    static final int CREATIVE_FORCE = 512;
    private int throttle = 25;
    private boolean local;
    private int output;
    private int burnRemainder;

    // The exposed tank is an inlet. Only the engine can spend stored fuel.
    final class FuelTank extends FluidTank {
        FuelTank() {
            super(CAPACITY, stack -> stack.getFluid() == Fluids.LAVA);
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return FluidStack.EMPTY;
        }

        @Override
        protected void onContentsChanged() {
            setChanged();
        }

        void consume() {
            super.drain(1, FluidAction.EXECUTE);
        }
    }

    final FuelTank tank = new FuelTank();

    ThrusterEntity(BlockPos pos, BlockState state) {
        super(Thrusters.ENTITY.get(), pos, state);
    }

    boolean creative() {
        return getBlockState().is(Thrusters.CREATIVE.get());
    }

    boolean fillBucket() {
        if (CAPACITY - tank.getFluidAmount() < 1000) return false;
        return tank.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.EXECUTE) == 1000;
    }

    int throttle() { return throttle; }
    int output() { return output; }
    boolean local() { return local; }

    void configure(int percent, boolean atNozzle) {
        throttle = Math.clamp(percent, 0, 100);
        local = atNozzle;
        setChanged();
        sendData();
    }

    @Override
    public void tick() {
        super.tick();
        if (level.isClientSide) {
            if (output > 0 && !level.tickRateManager().isFrozen()) exhaust();
            return;
        }
        float rpm = Math.abs(getSpeed());
        int next = 0;
        if (creative()) {
            if (rpm > 0 || level.hasNeighborSignal(worldPosition)) next = throttle;
        } else if (rpm > 0 && !tank.isEmpty()) {
            next = Math.min(throttle, (int) Math.ceil(rpm * 100 / MAX_RPM));
            // One mB per tick at full output. Keep hundredths across stops and saves.
            if (next > 0) {
                burnRemainder += next;
                if (burnRemainder >= 100) {
                    tank.consume();
                    burnRemainder -= 100;
                } else {
                    setChanged();
                }
            }
        }
        if (next != output) {
            output = next;
            sendData();
        }
    }

    @Override
    public void sable$physicsTick(ServerSubLevel body, RigidBodyHandle handle, double dt) {
        if (output == 0 || isRemoved()) return;
        Direction nozzle = getBlockState().getValue(ThrusterBlock.FACING);
        double impulse = (creative() ? CREATIVE_FORCE : MAX_FORCE) * output * dt / 100.0;
        Vector3d push = new Vector3d(nozzle.getStepX(), nozzle.getStepY(), nozzle.getStepZ()).mul(-impulse);
        var forces = body.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get());
        if (local) {
            var point = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5);
            forces.applyAndRecordPointForce(point, push);
        } else {
            forces.applyAndRecordPointForce(body.getMassTracker().getCenterOfMass(), push);
        }
    }

    private void exhaust() {
        Direction nozzle = getBlockState().getValue(ThrusterBlock.FACING);
        Vec3 axis = Vec3.atLowerCornerOf(nozzle.getNormal());
        Vec3 mouth = Vec3.atCenterOf(worldPosition).add(axis.scale(0.53));
        double power = output / 100.0;
        var random = level.random;
        for (int i = 0; i < 1 + output / 28; i++) {
            Vec3 p = mouth.offsetRandom(random, 0.24f);
            Vec3 v = axis.scale((0.055 + 0.48 * power) * (0.65 + random.nextDouble() * 0.35));
            level.addParticle(random.nextDouble() < power ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME,
                    p.x, p.y, p.z, v.x, v.y, v.z);
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putInt("Throttle", throttle);
        tag.putBoolean("LocalThrust", local);
        if (!creative()) {
            tag.putInt("Lava", tank.getFluidAmount());
            tag.putInt("BurnRemainder", burnRemainder);
        }
        if (clientPacket) tag.putInt("Output", output);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        throttle = Math.clamp(tag.getInt("Throttle"), 0, 100);
        local = tag.getBoolean("LocalThrust");
        if (!creative()) {
            tank.setFluid(new FluidStack(Fluids.LAVA, Math.clamp(tag.getInt("Lava"), 0, CAPACITY)));
            burnRemainder = Math.clamp(tag.getInt("BurnRemainder"), 0, 99);
        }
        output = clientPacket ? tag.getInt("Output") : 0;
    }
}
