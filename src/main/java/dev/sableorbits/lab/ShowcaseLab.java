package dev.sableorbits.lab;

import dan200.computercraft.shared.computer.blocks.AbstractComputerBlockEntity;
import dan200.computercraft.shared.computer.blocks.ComputerBlock;
import dan200.computercraft.shared.computer.core.ServerComputer;
import dev.sableorbits.gravity.GravityDevices;
import dev.sableorbits.gravity.GravityGenerator;
import dev.sableorbits.imaging.PhotoPrinter;
import dev.sableorbits.satellite.Workshop;
import dev.sableorbits.thruster.ThrusterBlock;
import dev.sableorbits.thruster.ThrusterEntity;
import dev.sableorbits.thruster.Thrusters;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/** CC-specific teaching save builder. No lesson code is injected in ordinary worlds. */
final class ShowcaseLab {
    private static final String DEMO = "/dev/sableorbits/showcase/";
    private static final String PROGRAMS = "/data/computercraft/lua/rom/programs/orbits/";

    record Stations(ServerComputer flight, ServerComputer ground) {}

    static Stations install(ServerLevel ground, BlockPos origin, ServerLevel space, BlockPos anchor) throws IOException {
        var pc = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("computercraft:computer_advanced"));
        build(ground, origin);
        var console = origin.above(2);
        ground.setBlockAndUpdate(console.west(), GravityDevices.GENERATOR.get().defaultBlockState());
        var generator = (GravityGenerator) ground.getBlockEntity(console.west());
        generator.configure(false, GravityGenerator.Mode.OPEN, 6, 50);
        ground.setBlockAndUpdate(console.east().below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        ground.setBlockAndUpdate(console.east(), Thrusters.CREATIVE.get().defaultBlockState()
                .setValue(ThrusterBlock.FACING, Direction.SOUTH));
        var engine = (ThrusterEntity) ground.getBlockEntity(console.east());
        engine.advanced = true;
        engine.configure(0, false);
        ground.setBlockAndUpdate(origin.offset(4, 1, 0), PhotoPrinter.BLOCK.get().defaultBlockState());

        // Parts for the manufacturing exercise, including exactly one kit's worth of iron.
        var locker = origin.offset(-6, 1, 0);
        ground.setBlockAndUpdate(locker, Blocks.BARREL.defaultBlockState());
        var barrel = (BarrelBlockEntity) ground.getBlockEntity(locker);
        barrel.setItem(0, new ItemStack(Items.IRON_BLOCK, 13));
        barrel.setItem(1, new ItemStack(pc, 2));
        barrel.setItem(2, new ItemStack(Items.DIAMOND_PICKAXE));
        Block fabricator = Workshop.FABRICATOR.get();
        ground.setBlockAndUpdate(locker.east(), fabricator.defaultBlockState());

        var flight = boot(space, anchor.below(), pc, "labflight", "first", "aim", "battery");
        var station = boot(ground, console, pc, "labdesk", "pulse", "hello", "jump");
        return new Stations(flight, station);
    }

    private static ServerComputer boot(ServerLevel level, BlockPos pos, Block block, String name,
                                       String... lessons) throws IOException {
        level.setBlockAndUpdate(pos, block.defaultBlockState().setValue(ComputerBlock.FACING, Direction.SOUTH));
        var computer = ((AbstractComputerBlockEntity) level.getBlockEntity(pos)).createServerComputer();
        copy(computer, DEMO + name + ".lua", "startup.lua");
        for (var lesson : lessons) copy(computer, PROGRAMS + lesson + ".lua", lesson + ".lua");
        computer.turnOn();
        return computer;
    }

    private static void copy(ServerComputer computer, String resource, String target) throws IOException {
        try (var data = ShowcaseLab.class.getResourceAsStream(resource)) {
            if (data == null) throw new IOException("Missing lesson " + resource);
            var disk = computer.createRootMount();
            if (disk.exists(target)) throw new IOException("File already exists " + target);
            try (var file = disk.openFile(target,
                    Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE))) {
                var buffer = ByteBuffer.wrap(data.readAllBytes());
                while (buffer.hasRemaining()) file.write(buffer);
            }
        }
    }

    private static void build(ServerLevel level, BlockPos base) {
        // Three labelled bays. A cyan lane leads directly from spawn to the console.
        for (int x = -9; x <= 9; x++) {
            for (int z = -4; z <= 7; z++) {
                boolean border = Math.abs(x) == 9 || z == -4 || z == 7;
                Block tile = border ? Blocks.POLISHED_DEEPSLATE : Blocks.SMOOTH_QUARTZ;
                if (z > 0 && z < 7 && Math.abs(x) == 1) tile = Blocks.CYAN_CONCRETE;
                if (Math.abs(x) % 4 == 0 && (z == 2 || z == -3 || z == 6)) tile = Blocks.SEA_LANTERN;
                put(level, base, x, 0, z, tile);
            }
            for (int y = 1; y <= 5; y++) {
                boolean pillar = Math.abs(x) == 9 || Math.abs(x) == 3;
                Block panel = pillar ? Blocks.DEEPSLATE_TILES : Blocks.BLUE_STAINED_GLASS;
                if (y == 1 || y == 4) panel = Blocks.GRAY_CONCRETE;
                if (y == 5) panel = pillar ? Blocks.SEA_LANTERN : Blocks.CYAN_CONCRETE;
                put(level, base, x, y, -2, panel);
            }
            if (Math.abs(x) <= 2) put(level, base, x, 1, 0, Blocks.POLISHED_DEEPSLATE);
        }
        for (int x : new int[]{-9, -3, 3, 9}) {
            for (int z = -1; z <= 2; z++) put(level, base, x, 5, z, Blocks.POLISHED_DEEPSLATE);
            put(level, base, x, 5, 3, Blocks.SEA_LANTERN);
        }
        for (int x = -9; x <= 9; x++) {
            if (Math.abs(x) > 3 && Math.abs(x) != 9) put(level, base, x, 5, 3, Blocks.QUARTZ_SLAB);
        }
        for (int y = 1; y <= 2; y++) put(level, base, 0, y, 7, Blocks.GRAY_CONCRETE);
        sign(level, base.offset(0, 2, 6), Direction.NORTH, "欢迎来飞行课", "转身沿蓝线走", "右键中间电脑", "先按 3 拍照");
        sign(level, base.offset(-6, 4, -1), "01  制作卫星", "取出 13 个铁块", "投入旁边的机器", "带电脑去太空");
        sign(level, base.offset(0, 4, -1), "02  飞行控制", "右键下方电脑", "按 3 拍摄地球", "按 7 测试推进");
        sign(level, base.offset(6, 4, -1), "03  学 Lua", "在主控按 0", "输入 hello", "再试 edit pulse");
        sign(level, base.offset(4, 4, -1), "照片打印机", "拍好后空手右键", "拿到照片后", "右键墙面粘贴");
        sign(level, base.offset(8, 4, -1), "返回实验台", "/flightlab", "查看飞船", "/flightlab fleet 1");
        sign(level, base.offset(-4, 4, -1), "查看卫星", "输入", "/flightlab", "加空格 satellite");
        sign(level, base.offset(2, 4, -1), "试着拍四张", "光学和红外", "紫外和深度图", "贴在身后墙上");
        for (int x = -8; x <= 8; x++) {
            if (Math.abs(x) <= 1) continue;
            for (int y = 1; y <= 4; y++) put(level, base, x, y, 7, Blocks.WHITE_CONCRETE);
        }
        for (int x = 5; x <= 7; x++) put(level, base, x, 1, 0, Blocks.BOOKSHELF);
        put(level, base, 6, 2, 0, Blocks.LECTERN);
    }

    private static void put(ServerLevel level, BlockPos base, int x, int y, int z, Block block) {
        level.setBlock(base.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void sign(ServerLevel level, BlockPos pos, String... lines) {
        sign(level, pos, Direction.SOUTH, lines);
    }

    private static void sign(ServerLevel level, BlockPos pos, Direction facing, String... lines) {
        level.setBlockAndUpdate(pos, Blocks.DARK_OAK_WALL_SIGN.defaultBlockState()
                .setValue(WallSignBlock.FACING, facing));
        var text = new SignText().setColor(DyeColor.WHITE).setHasGlowingText(true);
        for (int i = 0; i < lines.length; i++) text = text.setMessage(i, Component.literal(lines[i]));
        ((SignBlockEntity) level.getBlockEntity(pos)).setText(text, true);
    }
}
