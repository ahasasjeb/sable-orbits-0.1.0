package lvjia.nadir.universe;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.MapColor;

/** Static photosphere. Only the skin emits block light, with no liquid or block ticks. */
public final class SolarPlasmaBlock extends Block {
    public static final IntegerProperty HEAT = IntegerProperty.create("heat", 0, 3);

    public SolarPlasmaBlock() {
        super(Properties.of().strength(2).noLootTable()
                .mapColor(state -> switch (state.getValue(HEAT)) {
                    case 1 -> MapColor.COLOR_RED;
                    case 3 -> MapColor.COLOR_YELLOW;
                    default -> MapColor.COLOR_ORANGE;
                })
                .lightLevel(state -> switch (state.getValue(HEAT)) {
                    case 0 -> 0;
                    case 1 -> 12;
                    default -> 15;
                }));
        registerDefaultState(defaultBlockState().setValue(HEAT, 2));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HEAT);
    }
}
