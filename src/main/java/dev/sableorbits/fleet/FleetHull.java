package dev.sableorbits.fleet;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.sableorbits.gravity.GravityDevices;
import dev.sableorbits.gravity.GravityGenerator;
import dev.sableorbits.thruster.ThrusterBlock;
import dev.sableorbits.thruster.ThrusterEntity;
import dev.sableorbits.thruster.Thrusters;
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

/** All offsets are relative to the navigation console. The nose points north. */
final class FleetHull {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final Block[] TRIM = {Blocks.CYAN_CONCRETE, Blocks.ORANGE_CONCRETE,
            Blocks.RED_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.LIME_CONCRETE};
    private static final BlockPos[] SEATS = {new BlockPos(0, 0, 1), new BlockPos(2, 0, 1),
            new BlockPos(2, 0, -2), new BlockPos(2, 0, 4)};
    static final String PILOT = "sable_orbits_pilot";
    static final BlockPos BUNKER = new BlockPos(-1, 0, 2);
    private final ServerLevel level;
    private final BlockPos anchor;
    private final FleetRoute.Size size;
    private final Block trim;
    private final int w, length, roof;

    private FleetHull(ServerSubLevel body, FleetRoute route) {
        level = body.getLevel();
        anchor = body.getPlot().getCenterBlock();
        size = route.size();
        trim = TRIM[route.livery()];
        w = size.halfWidth;
        length = size.halfLength;
        roof = roof(size);
        ChunkPos.rangeClosed(new ChunkPos(anchor.offset(-w - 2, 0, -length - 2)),
                new ChunkPos(anchor.offset(w + 2, 0, length + 2))).forEach(body.getPlot()::newEmptyChunk);
    }

    static void build(ServerSubLevel body, FleetRoute route) {
        var ship = new FleetHull(body, route);
        ship.cabin();
        ship.outfit();
        ship.propulsion();
    }

    private static int roof(FleetRoute.Size size) {
        return size == FleetRoute.Size.SCOUT ? 2 : 3;
    }

    private void place(int x, int y, int z, Block block) {
        level.setBlock(anchor.offset(x, y, z), block.defaultBlockState(), FLAGS);
    }

    private void cabin() {
        // Taper the bow, leave a walkable central aisle and fit windows along the bridge.
        for (int z = -length; z <= length; z++) {
            int width = w - Math.max(0, 2 - (z + length));
            for (int x = -width; x <= width; x++) {
                boolean edge = Math.abs(x) == width || Math.abs(z) == length;
                place(x, -1, z, edge ? Blocks.POLISHED_DEEPSLATE : Blocks.SMOOTH_STONE);
                boolean skylight = !edge && x == -w + 1 && z >= -length + 2;
                place(x, roof, z, skylight ? Blocks.GLASS : edge ? trim
                        : x == 0 && Math.abs(z) % 3 == 0 ? Blocks.SEA_LANTERN : Blocks.SMOOTH_QUARTZ);
                if (!edge) continue;
                for (int y = 0; y < roof; y++) {
                    boolean window = y == 1 && z < length && (z < -length + 2 || z % 3 != 0);
                    place(x, y, z, window ? Blocks.LIGHT_BLUE_STAINED_GLASS
                            : y == 0 && z % 4 == 0 ? trim : Blocks.WHITE_CONCRETE);
                }
            }
        }
        // A manually operated hatch works even with a dead computer.
        BlockState hatch = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        level.setBlock(anchor.south(length), hatch, FLAGS);
        level.setBlock(anchor.south(length).above(), hatch.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), FLAGS);
        for (int side : new int[]{-1, 1}) {
            for (int z = 0; z < length; z++) {
                place(side * (w + 1), -1, z, Blocks.POLISHED_DEEPSLATE);
                if (z > 0) place(side * (w + 2), -1, z, z == length - 1 ? trim : Blocks.BLUE_STAINED_GLASS);
            }
            place(side * w, 1, length, Blocks.REDSTONE_LAMP);
            place(side, 1, -length, Blocks.SEA_LANTERN);
        }
    }

    private void outfit() {
        BlockState console = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced"))
                .defaultBlockState().trySetValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        level.setBlock(anchor, console, FLAGS);
        place(0, -1, -1, GravityDevices.GENERATOR.get());
        if (level.getBlockEntity(anchor.offset(0, -1, -1)) instanceof GravityGenerator gravity)
            gravity.configure(true, GravityGenerator.Mode.AUTO, length + 3, 100);
        for (int i = 0; i < size.crew + (size == FleetRoute.Size.FREIGHTER ? 1 : 0); i++) {
            var seat = AllBlocks.SEATS.get(i == 0 ? DyeColor.ORANGE : DyeColor.CYAN).get();
            level.setBlock(anchor.offset(SEATS[i]), seat.defaultBlockState(), FLAGS);
        }
        BlockPos bunker = anchor.offset(BUNKER);
        level.setBlock(bunker, Blocks.BARREL.defaultBlockState(), FLAGS);
        if (level.getBlockEntity(bunker) instanceof BarrelBlockEntity barrel) {
            for (int i = 0; i < size.buckets; i++) barrel.setItem(i, new ItemStack(Items.LAVA_BUCKET));
        }
        place(1, 0, -1, Blocks.CARTOGRAPHY_TABLE);
        place(1, 0, -2, Blocks.CRAFTING_TABLE);
        if (size != FleetRoute.Size.SCOUT) {
            place(w - 1, 0, 3, Blocks.SMOKER);
            place(w - 1, 0, 4, Blocks.COMPOSTER);
            place(1, 0, -3, Blocks.BOOKSHELF);
            place(2, 0, 0, Blocks.LECTERN);
        }
        if (size == FleetRoute.Size.FREIGHTER) {
            place(3, 0, -4, Blocks.SMITHING_TABLE);
            place(3, 0, -3, Blocks.BLAST_FURNACE);
            place(w - 1, 0, -2, Blocks.BARREL);
            place(w - 1, 0, -1, Blocks.BARREL);
            place(1, 0, 5, Blocks.LOOM);
        }
        int plots = switch (size) { case SCOUT -> 2; case COURIER -> 6; case FREIGHTER -> 9; };
        CropBlock[] crops = {(CropBlock) Blocks.WHEAT, (CropBlock) Blocks.CARROTS, (CropBlock) Blocks.POTATOES};
        // A recessed, covered reservoir hydrates all plots within four blocks, including replanted crops.
        var water = anchor.offset(2 - w, -1, 2 - length + plots / 2);
        level.setBlock(water.below(), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), FLAGS);
        level.setBlock(water, Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE,
                SlabType.TOP).setValue(BlockStateProperties.WATERLOGGED, true), FLAGS);
        for (int i = 0; i < plots; i++) {
            var field = anchor.offset(1 - w, -1, 2 - length + i);
            // Farmland has a partial collision shape, so the airtight hull passes underneath it.
            level.setBlock(field.below(), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), FLAGS);
            level.setBlock(field, Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7), FLAGS);
            var crop = crops[i % crops.length];
            level.setBlock(field.above(), crop.getStateForAge(crop.getMaxAge()), FLAGS);
        }
    }

    static BlockPos nozzle(BlockPos anchor, FleetRoute.Size size, Direction direction) {
        return switch (direction.getAxis()) {
            case X -> anchor.south().relative(direction, size.halfWidth + 2);
            case Z -> anchor.west().relative(direction, size.halfLength + 2);
            case Y -> anchor.offset(1, direction == Direction.UP ? roof(size) + 2 : -3, 2);
        };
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
        for (int i = 0; i < crew + (route.size() == FleetRoute.Size.FREIGHTER ? 1 : 0); i++) {
            Mob member = i < crew ? EntityType.VILLAGER.create(level) : EntityType.IRON_GOLEM.create(level);
            if (member == null) continue;
            BlockPos seat = body.getPlot().getCenterBlock().offset(SEATS[i]);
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
