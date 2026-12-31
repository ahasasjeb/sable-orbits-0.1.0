package lvjia.nadir.thruster;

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
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.joml.Vector3d;

public final class ThrusterEntity extends KineticBlockEntity implements BlockEntitySubLevelActor {
    public static final int CAPACITY = 4000;
    public static final int MAX_RPM = 128;
    public static final int MAX_FORCE = 128;
    static final int CREATIVE_FORCE = 512;
    private final Vector3d nozzlePosition;
    private final Vector3d impulseScratch = new Vector3d();
    int serial;
    String alias = "";
    public boolean advanced;
    private boolean registered;
    private int pulse;
    private int throttle = 25;
    private boolean local;
    private int output;
    private int burnRemainder;

    // The exposed tank is an inlet. Only the engine can spend stored fuel.
    public final class FuelTank extends FluidTank {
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

    public final FuelTank tank = new FuelTank();

    ThrusterEntity(BlockPos pos, BlockState state) {
        super(Thrusters.ENTITY.get(), pos, state);
        nozzlePosition = new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    public boolean creative() {
        return getBlockState().is(Thrusters.CREATIVE.get());
    }

    public boolean fillBucket() {
        if (CAPACITY - tank.getFluidAmount() < 1000) return false;
        return tank.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.EXECUTE) == 1000;
    }

    public int throttle() { return throttle; }
    public int output() { return output; }
    public boolean local() { return local; }

    public void configure(int percent, boolean atNozzle) {
        setPower(percent, atNozzle, 0);
    }

    public void pulse(int power, int ticks) {
        setPower(power, local, ticks);
    }

    void setLocal(boolean atNozzle) {
        setPower(throttle, atNozzle, pulse);
    }

    private void setPower(int percent, boolean atNozzle, int ticks) {
        int next = Math.clamp(percent, 0, 100);
        // Renewing the same pulse only extends the in-memory deadline. Active pulses save as zero.
        boolean changed = throttle != next || local != atNozzle || (pulse > 0) != (ticks > 0);
        pulse = ticks;
        if (!changed) return;
        throttle = next;
        local = atNozzle;
        // The menu has its own DataSlots. Exhaust syncs once in tick() if actual output changed.
        setChanged();
    }

    public String id() {
        identify();
        return EngineNames.id(serial);
    }

    void identify() {
        if (!registered && level instanceof net.minecraft.server.level.ServerLevel server) {
            EngineNames.get(server).claim(this);
            registered = true;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level.isClientSide) {
            if (output > 0 && !level.tickRateManager().isFrozen()) exhaust();
            return;
        }
        identify();
        if (throttle == 0 && output == 0 && pulse == 0) return;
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
        if (pulse > 0 && --pulse == 0) configure(0, local);
        if (next != output) {
            output = next;
            sendData();
        }
    }

    private double force() {
        return (creative() ? CREATIVE_FORCE : MAX_FORCE) * output / 100.0;
    }

    @Override
    public void sable$physicsTick(ServerSubLevel body, RigidBodyHandle handle, double dt) {
        if (output == 0 || isRemoved()) return;
        Direction nozzle = getBlockState().getValue(ThrusterBlock.FACING);
        double impulse = force() * dt;
        // Sable retains impulse references only while recording individual forces.
        var push = body.isTrackingIndividualQueuedForces() ? new Vector3d() : impulseScratch;
        push.set(nozzle.getStepX(), nozzle.getStepY(), nozzle.getStepZ()).mul(-impulse);
        var forces = body.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get());
        forces.applyAndRecordPointForce(local ? nozzlePosition : body.getMassTracker().getCenterOfMass(), push);
    }

    private void exhaust() {
        Direction nozzle = getBlockState().getValue(ThrusterBlock.FACING);
        int dx = nozzle.getStepX(), dy = nozzle.getStepY(), dz = nozzle.getStepZ();
        double x = worldPosition.getX() + 0.5 + dx * 0.53;
        double y = worldPosition.getY() + 0.5 + dy * 0.53;
        double z = worldPosition.getZ() + 0.5 + dz * 0.53;
        double power = output / 100.0;
        var random = level.random;
        for (int i = 0; i < 1 + output / 28; i++) {
            double speed = (0.055 + 0.48 * power) * (0.65 + random.nextDouble() * 0.35);
            level.addParticle(random.nextDouble() < power ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME,
                    x + (random.nextFloat() - 0.5) * 0.24, y + (random.nextFloat() - 0.5) * 0.24,
                    z + (random.nextFloat() - 0.5) * 0.24, dx * speed, dy * speed, dz * speed);
        }
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket) {
            tag.putInt("Output", output);
            return;
        }
        tag.putInt("Serial", serial);
        tag.putString("Alias", alias);
        tag.putBoolean("Advanced", advanced);
        tag.putInt("Throttle", pulse > 0 ? 0 : throttle);
        tag.putBoolean("LocalThrust", local);
        if (!creative()) {
            tag.putInt("Lava", tank.getFluidAmount());
            tag.putInt("BurnRemainder", burnRemainder);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            output = tag.getInt("Output");
            return;
        }
        serial = tag.getInt("Serial");
        alias = tag.getString("Alias");
        advanced = tag.getBoolean("Advanced");
        registered = false;
        pulse = 0;
        throttle = Math.clamp(tag.getInt("Throttle"), 0, 100);
        local = tag.getBoolean("LocalThrust");
        if (!creative()) {
            tank.setFluid(new FluidStack(Fluids.LAVA, Math.clamp(tag.getInt("Lava"), 0, CAPACITY)));
            burnRemainder = Math.clamp(tag.getInt("BurnRemainder"), 0, 99);
        }
        output = 0;
    }
}
