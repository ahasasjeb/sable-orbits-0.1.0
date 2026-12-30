package dev.sableorbits.fleet;

import com.simibubi.create.api.stress.BlockStressValues;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.SableOrbits;
import dev.sableorbits.thruster.ThrusterBlock;
import dev.sableorbits.thruster.ThrusterEntity;
import dev.sableorbits.thruster.Thrusters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** A ship's built-in pump cannot be collected or used to drive an arbitrary Create network. */
public final class FleetDrive extends DirectionalKineticBlock implements IBE<FleetDrive.Pump> {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SableOrbits.ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SableOrbits.ID);
    static final DeferredBlock<FleetDrive> BLOCK = BLOCKS.register("fleet_drive", FleetDrive::new);
    private static final Supplier<BlockEntityType<Pump>> ENTITY = ENTITIES.register("fleet_drive",
            () -> BlockEntityType.Builder.of(Pump::new, BLOCK.get()).build(null));

    private FleetDrive() {
        super(Properties.of().strength(4, 6).sound(SoundType.METAL).noLootTable());
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        bus.addListener((FMLCommonSetupEvent event) ->
                event.enqueueWork(() -> BlockStressValues.CAPACITIES.register(BLOCK.get(), () -> 8)));
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        if (face != state.getValue(FACING)) return false;
        var nozzle = level.getBlockState(pos.relative(face));
        return nozzle.is(Thrusters.LAVA.get()) && nozzle.getValue(ThrusterBlock.FACING) == face;
    }

    @Override public Class<Pump> getBlockEntityClass() { return Pump.class; }
    @Override public BlockEntityType<Pump> getBlockEntityType() { return ENTITY.get(); }

    static final class Pump extends GeneratingKineticBlockEntity {
        Pump(BlockPos pos, BlockState state) {
            super(ENTITY.get(), pos, state);
        }

        @Override
        public void initialize() {
            super.initialize();
            if (!hasSource()) updateGeneratedRotation();
        }

        @Override
        public float getGeneratedSpeed() {
            if (level instanceof ServerLevel server) {
                if (!SableOrbits.COMPUTERS || !SableOrbits.isSpace(server)
                        || !(Sable.HELPER.getContaining(server, worldPosition) instanceof ServerSubLevel ship)) return 0;
                var route = Fleet.get(server).route(ship);
                var face = getBlockState().getValue(FACING);
                if (route == null || !FleetHull.nozzle(ship.getPlot().getCenterBlock(), route.size(), face)
                        .equals(worldPosition.relative(face))) return 0;
            }
            return ThrusterEntity.MAX_RPM;
        }
    }
}
