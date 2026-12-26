package net.jhjack.gameplay.tutorial;

import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

/** Enclosed lookout in the dedicated practice dimension. All offsets are relative to the feet. */
public final class PracticeDeck {
    private static final int EDGE = 11, ROOF = 6;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
    private static final Block TRIM = Blocks.POLISHED_BLACKSTONE;
    private static final Block TEAL = Blocks.PRISMARINE_BRICKS;
    private static final Block GOLD = Blocks.GOLD_BLOCK;
    private static final Block LIGHT = Blocks.SEA_LANTERN;

    private final ServerLevel level;
    private final int feet;

    private PracticeDeck(ServerLevel level) {
        this.level = level;
        this.feet = floorHeight(level);
    }

    public static int build(ServerLevel level) {
        var deck = new PracticeDeck(level);
        deck.enclosure();
        deck.station(-8, Blocks.OAK_LOG, "01  取原木 ×3", "右键橡木原木", "先备好木材");
        deck.station(-4, Blocks.OAK_PLANKS, "02  拼工作台", "右键橡木木板", "木板摆成 2×2");
        deck.station(0, Blocks.CRAFTING_TABLE, "03  合成木镐", "右键工作台", "三木板＋两木棍");
        deck.station(4, Blocks.STONE, "04  挖圆石 ×8", "右键石头", "普通镐采出圆石");
        deck.station(8, Blocks.FURNACE, "05  合成熔炉", "右键熔炉", "八块圆石围一圈");
        deck.help(-7, Direction.EAST);
        deck.help(7, Direction.WEST);
        return deck.feet;
    }

    private static int floorHeight(ServerLevel level) {
        int low = level.getMinY() + 3, high = level.getMaxY() - ROOF;
        // Look for our buried datum first. Sampling the glazing on a second build
        // would otherwise move the whole deck up on every server restart.
        var pos = new BlockPos.MutableBlockPos();
        for (int y = high; y >= low; y--) {
            if (level.getBlockState(pos.set(0, y - 2, 7)).is(Blocks.LODESTONE)
                    && level.getBlockState(pos.set(0, y - 3, 7)).is(Blocks.REINFORCED_DEEPSLATE)
                    && level.getBlockState(pos.set(0, y - 1, 7)).is(LIGHT)) return y;
        }
        // A single floating feature should not lift the player far above the landscape.
        int[] heights = new int[25];
        int next = 0;
        for (int x = -10; x <= 10; x += 5)
            for (int z = -10; z <= 10; z += 5)
                heights[next++] = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        Arrays.sort(heights);
        return Math.clamp(heights[20] <= low ? 112 : heights[20] + 6, low, high);
    }

    private void enclosure() {
        for (int x = -EDGE; x <= EDGE; x++) for (int z = -EDGE; z <= EDGE; z++) {
            int ax = Math.abs(x), az = Math.abs(z);
            boolean edge = ax == EDGE || az == EDGE;
            boolean pillar = edge && (ax == EDGE && az == EDGE || x == 0 || z == 0);
            set(x, -1, z, paving(x, z));
            for (int y = 0; y < ROOF; y++) {
                Block block = Blocks.AIR;
                if (pillar) block = switch (y) {
                    case 0, 5 -> TRIM;
                    case 1, 4 -> LIGHT;
                    default -> TEAL;
                };
                else if (edge) block = y == 0 ? Blocks.DARK_PRISMARINE : Blocks.GLASS;
                set(x, y, z, block);
            }
            // Fine ribs divide an otherwise clear skylight. The corner lamps also
            // illuminate the back gallery behind the five stations.
            Block roof = Blocks.GLASS;
            if (edge) roof = TRIM;
            else if (ax == 9 || az == 9) roof = ax == az ? LIGHT : TEAL;
            else if (ax == 5 && az == 5) roof = LIGHT;
            set(x, ROOF, z, roof);
        }
        set(0, -3, 7, Blocks.REINFORCED_DEEPSLATE);
        set(0, -2, 7, Blocks.LODESTONE);
    }

    private static Block paving(int x, int z) {
        int ax = Math.abs(x), az = Math.abs(z);
        int ring = Math.max(ax, az);
        if (ring == EDGE) return TRIM;
        if (ring == EDGE - 1) return ax % 4 == 0 || az % 4 == 0 ? LIGHT : TEAL;
        if (z == 2 && ax <= 8) return ax % 4 == 0 ? LIGHT : TEAL;
        if (z == 1 && ax % 4 == 0) return GOLD;
        if (z >= 3 && z <= 8 && ax <= 2) {
            if (ax == 2) return z == 7 ? GOLD : TEAL;
            if (ax == 0 && (z == 4 || z == 7)) return LIGHT;
            return Blocks.SMOOTH_QUARTZ;
        }
        if (z <= -4 && (ax == 4 || ax == 8) && z == -6) return LIGHT;
        if (z < -3 || z > 8) return Blocks.DARK_PRISMARINE;
        return (ax + az) % 2 == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS;
    }

    private void station(int x, Block target, String title, String action, String tip) {
        set(x, 0, 0, Blocks.CHISELED_QUARTZ_BLOCK);
        BlockState state = target.defaultBlockState();
        if (target == Blocks.FURNACE)
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        set(x, 1, 0, state);
        set(x, 0, -1, TEAL);
        set(x, 1, -1, LIGHT);
        for (int side : new int[] {-1, 1}) {
            set(x + side, 0, -1, TRIM);
            set(x + side, 0, -2, TEAL);
            set(x + side, 1, -2, Blocks.DARK_PRISMARINE);
            set(x + side, 2, -2, Blocks.SEA_LANTERN);
        }
        for (int y = 0; y <= 2; y++) set(x, y, -2, TRIM);
        set(x, 3, -2, GOLD);
        sign(x, 2, -1, Direction.SOUTH, title, action, "────────", tip);
    }

    private void help(int x, Direction facing) {
        for (int z = 5; z <= 7; z++) {
            set(x, 0, z, TEAL);
            set(x, 1, z, TRIM);
            set(x, 2, z, z == 6 ? LIGHT : Blocks.DARK_PRISMARINE);
        }
        int front = x + facing.getStepX();
        sign(front, 1, 5, facing, "查看图文指南", "/guide", "", "从 01 开始");
        sign(front, 1, 6, facing, "下一步做什么", "/tutorial hint", "", "查看练习提示");
        sign(front, 1, 7, facing, "返回原来的世界", "/tutorial leave", "", "随时可以离开");
    }

    private void sign(int x, int y, int z, Direction facing, String a, String b, String c, String d) {
        var state = Blocks.DARK_OAK_WALL_SIGN.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
        set(x, y, z, state);
        if (level.getBlockEntity(new BlockPos(x, feet + y, z)) instanceof SignBlockEntity sign) {
            List<Component> lines = List.of(Component.literal(a), Component.literal(b),
                    Component.literal(c), Component.literal(d));
            sign.setText(new SignText(lines, lines, DyeColor.YELLOW, true), SignTextSlot.FRONT);
            sign.setWaxed(true);
        }
    }

    private void set(int x, int y, int z, Block block) {
        set(x, y, z, block.defaultBlockState());
    }

    private void set(int x, int y, int z, BlockState state) {
        var pos = new BlockPos(x, feet + y, z);
        if (level.getBlockState(pos) != state) level.setBlock(pos, state, FLAGS);
    }
}
