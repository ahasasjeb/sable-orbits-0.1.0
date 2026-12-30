package lvjia.nadir.fleet;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import lvjia.nadir.gravity.GravityDevices;
import lvjia.nadir.gravity.GravityGenerator;
import lvjia.nadir.imaging.device.CameraBlock;
import lvjia.nadir.imaging.device.CameraDevices;
import lvjia.nadir.thruster.ThrusterBlock;
import lvjia.nadir.thruster.ThrusterEntity;
import lvjia.nadir.thruster.Thrusters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.joml.Vector3d;

import java.util.Locale;
import java.util.Map;

/** All offsets are relative to the navigation console. The nose points north. */
final class FleetHull {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final Block[] TRIM = {Blocks.CYAN_CONCRETE, Blocks.ORANGE_CONCRETE,
            Blocks.RED_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.LIME_CONCRETE};
    private static final Map<FleetRoute.Size, HullBlueprint> PLANS = plans();
    static final String PILOT = "sable_orbits_pilot";

    private final ServerLevel level;
    private final BlockPos anchor;
    private final FleetRoute.Size size;
    private final Block trim;
    private final HullBlueprint plan;

    private static Map<FleetRoute.Size, HullBlueprint> plans() {
        var plans = new java.util.EnumMap<FleetRoute.Size, HullBlueprint>(FleetRoute.Size.class);
        for (var size : FleetRoute.Size.values()) {
            var plan = HullBlueprint.read(size.name().toLowerCase(Locale.ROOT));
            if (plan.seats.size() != size.crew + (size == FleetRoute.Size.FREIGHTER ? 1 : 0))
                throw new IllegalStateException("Crew does not fit " + size);
            plans.put(size, plan);
        }
        return plans;
    }

    private FleetHull(ServerSubLevel body, FleetRoute route) {
        level = body.getLevel();
        anchor = body.getPlot().getCenterBlock();
        size = route.size();
        trim = TRIM[route.livery()];
        plan = PLANS.get(size);
        ChunkPos.rangeClosed(new ChunkPos(anchor.offset(plan.minX, 0, plan.minZ)),
                new ChunkPos(anchor.offset(plan.maxX, 0, plan.maxZ))).forEach(body.getPlot()::newEmptyChunk);
    }

    static void build(ServerSubLevel body, FleetRoute route) {
        var ship = new FleetHull(body, route);
        for (var cell : ship.plan.cells) ship.install(cell);
        ship.propulsion();
    }

    private static BlockPos at(BlockPos origin, HullBlueprint.Cell c) {
        return origin.offset(c.x(), c.y(), c.z());
    }

    static BlockPos bunker(BlockPos anchor, FleetRoute.Size size) {
        return at(anchor, PLANS.get(size).fixture('K'));
    }

    static BlockPos nozzle(BlockPos anchor, FleetRoute.Size size, Direction direction) {
        char port = switch (direction) {
            case DOWN -> 'D'; case UP -> 'U'; case NORTH -> 'N';
            case SOUTH -> 'S'; case WEST -> 'W'; case EAST -> 'E';
        };
        return at(anchor, PLANS.get(size).fixture(port));
    }

    private void install(HullBlueprint.Cell cell) {
        char part = cell.part();
        // Run Create's shaft/nozzle neighbour updates only once all the hull blocks are in place.
        if (part == 'J' || HullBlueprint.PORTS.indexOf(part) >= 0) return;
        BlockState state = switch (part) {
            // Pressure shell, spar, greenhouse, fleet stripe and passive radiator blades.
            case 'q' -> Blocks.SMOOTH_QUARTZ.defaultBlockState();
            case 'i' -> Blocks.WHITE_CONCRETE.defaultBlockState();
            case 'a' -> Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
            case 'p' -> Blocks.SMOOTH_STONE.defaultBlockState();
            case 'k' -> Blocks.POLISHED_DEEPSLATE.defaultBlockState();
            case 'b' -> Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState();
            case 'g' -> Blocks.GLASS.defaultBlockState();
            case 'r' -> trim.defaultBlockState();
            case '*' -> Blocks.SEA_LANTERN.defaultBlockState();
            case 'e' -> Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState();
            case 't' -> Blocks.DARK_PRISMARINE_SLAB.defaultBlockState();
            case 'd' -> Blocks.WAXED_CUT_COPPER.defaultBlockState();

            case 'H', 'h' -> Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH)
                    .setValue(DoorBlock.HALF, part == 'H' ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
            case 'C' -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced"))
                    .defaultBlockState().trySetValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            case 'G' -> GravityDevices.GENERATOR.get().defaultBlockState();
            case 'M' -> CameraDevices.CAMERA.get().defaultBlockState().setValue(CameraBlock.FACING, Direction.DOWN);
            case 'P', 's' -> AllBlocks.SEATS.get(part == 'P' ? DyeColor.ORANGE : DyeColor.CYAN).get().defaultBlockState();
            case 'K', 'B' -> Blocks.BARREL.defaultBlockState();
            case 'm' -> Blocks.CARTOGRAPHY_TABLE.defaultBlockState();
            case 'c' -> Blocks.CRAFTING_TABLE.defaultBlockState();
            case 'n' -> Blocks.SMOKER.defaultBlockState();
            case 'j' -> Blocks.COMPOSTER.defaultBlockState();
            case 'l' -> Blocks.BOOKSHELF.defaultBlockState();
            case 'v' -> Blocks.LECTERN.defaultBlockState();
            case 'u' -> Blocks.SMITHING_TABLE.defaultBlockState();
            case 'A' -> Blocks.BLAST_FURNACE.defaultBlockState();
            case 'L' -> Blocks.LOOM.defaultBlockState();

            // The farm and its covered water source have a separate full-block pressure floor.
            case 'w' -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,
                    SlabType.TOP).setValue(BlockStateProperties.WATERLOGGED, true);
            case 'f' -> Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
            case '1', '2', '3' -> {
                var crop = (CropBlock) (part == '1' ? Blocks.WHEAT : part == '2' ? Blocks.CARROTS : Blocks.POTATOES);
                yield crop.getStateForAge(crop.getMaxAge());
            }
            default -> throw new IllegalStateException("Unmapped hull block " + part);
        };
        var pos = at(anchor, cell);
        level.setBlock(pos, state, FLAGS);
        if (part == 'G' && level.getBlockEntity(pos) instanceof GravityGenerator gravity)
            gravity.configure(true, GravityGenerator.Mode.AUTO, size.halfLength + 3, 100);
        if (part == 'K' && level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)
            for (int i = 0; i < size.buckets; i++) barrel.setItem(i, new ItemStack(Items.LAVA_BUCKET));
    }

    private void propulsion() {
        for (var direction : Direction.values()) {
            BlockPos nozzle = nozzle(anchor, size, direction);
            BlockPos shaft = nozzle.relative(direction.getOpposite());
            level.setBlock(shaft, FleetDrive.BLOCK.get().defaultBlockState()
                    .setValue(FleetDrive.FACING, direction), FLAGS);
            level.setBlock(nozzle, Thrusters.LAVA.get().defaultBlockState().setValue(ThrusterBlock.FACING, direction),
                    Block.UPDATE_ALL);
            if (level.getBlockEntity(nozzle) instanceof ThrusterEntity engine) {
                engine.advanced = true;
                engine.configure(0, false);
                for (int i = 0; i < ThrusterEntity.CAPACITY / 1000; i++) engine.fillBucket();
            }
        }
    }

    static void board(ServerSubLevel body, FleetRoute route) {
        var level = body.getLevel();
        int crew = route.size().crew;
        var seats = PLANS.get(route.size()).seats;
        for (int i = 0; i < seats.size(); i++) {
            Mob member = i < crew ? EntityType.VILLAGER.create(level) : EntityType.IRON_GOLEM.create(level);
            if (member == null) continue;
            BlockPos seat = at(body.getPlot().getCenterBlock(), seats.get(i));
            var at = body.logicalPose().transformPosition(new Vector3d(seat.getX() + 0.5, seat.getY(), seat.getZ() + 0.5));
            member.moveTo(at.x, at.y, at.z, 180, 0);
            member.addTag("sable_orbits_crew");
            member.finalizeSpawn(level, level.getCurrentDifficultyAt(BlockPos.containing(at.x, at.y, at.z)),
                    MobSpawnType.STRUCTURE, null);
            member.setPersistenceRequired();
            member.setNoAi(true);
            if (member instanceof Villager villager) {
                var job = i == 0 ? VillagerProfession.CARTOGRAPHER : VillagerProfession.FARMER;
                villager.setVillagerData(villager.getVillagerData().setProfession(job));
            }
            if (i == 0) member.setCustomName(Component.literal("Pilot " + route.number()));
            if (!level.addFreshEntity(member)) continue;
            SeatBlock.sitDown(level, seat, member);
            if (i == 0 && member instanceof Villager && member.isPassenger())
                body.getUserDataTag().putUUID(PILOT, member.getUUID());
        }
    }
}
