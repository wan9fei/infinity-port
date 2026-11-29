package net.jhjack.infinity.worldgen.shape;

import java.util.List;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * 20w14inf's {@code ColoredBlocks}: the eight families of dyeable blocks, each in the vanilla
 * sixteen-colour order.
 *
 * <p>26.3 flattened the old {@code WHITE_WOOL}/{@code ORANGE_WOOL}/… constants into
 * {@code ColorCollection<Block>} fields; {@link net.minecraft.world.level.block.ColorCollection#asList()}
 * returns the sixteen blocks in exactly the order the original array used (white, orange, magenta,
 * light_blue, yellow, lime, pink, gray, light_gray, cyan, purple, blue, brown, green, red, black).
 * That order is load bearing: {@code RainbowBlockProvider} stripes a shape with
 * {@code states.get(abs(x+y+z) % states.size())}, and
 * {@code Util.randomObject(random, COLORED_BLOCKS)} is one {@code nextInt(8)} over {@link #GROUPS}.
 *
 * <p>Do not reorder or sort either level.
 */
public final class ColoredBlocks {

    /** {@code minecraft:white_carpet} … {@code minecraft:black_carpet}. */
    public static final List<Block> CARPETS = Blocks.CARPET.asList();

    /** {@code minecraft:white_wool} … {@code minecraft:black_wool}. */
    public static final List<Block> WOOLS = Blocks.WOOL.asList();

    /** {@code minecraft:white_stained_glass} … {@code minecraft:black_stained_glass}. */
    public static final List<Block> STAINED_GLASS = Blocks.STAINED_GLASS.asList();

    /** {@code minecraft:white_stained_glass_pane} … {@code minecraft:black_stained_glass_pane}. */
    public static final List<Block> STAINED_GLASS_PANES = Blocks.STAINED_GLASS_PANE.asList();

    /** {@code minecraft:white_terracotta} … {@code minecraft:black_terracotta} (26.3: {@code DYED_TERRACOTTA}). */
    public static final List<Block> TERRACOTTA = Blocks.DYED_TERRACOTTA.asList();

    /** {@code minecraft:white_glazed_terracotta} … {@code minecraft:black_glazed_terracotta}. */
    public static final List<Block> GLAZED_TERRACOTTA = Blocks.GLAZED_TERRACOTTA.asList();

    /** {@code minecraft:white_concrete} … {@code minecraft:black_concrete}. */
    public static final List<Block> CONCRETE = Blocks.CONCRETE.asList();

    /** {@code minecraft:white_concrete_powder} … {@code minecraft:black_concrete_powder}. */
    public static final List<Block> CONCRETE_POWDERS = Blocks.CONCRETE_POWDER.asList();

    /**
     * {@code ColoredBlocks.COLORED_BLOCKS}: the eight families in the original array order
     * (wools, carpets, stained glass, panes, terracotta, glazed terracotta, concrete, powders).
     */
    public static final List<List<Block>> GROUPS = List.of(
            WOOLS, CARPETS, STAINED_GLASS, STAINED_GLASS_PANES,
            TERRACOTTA, GLAZED_TERRACOTTA, CONCRETE, CONCRETE_POWDERS);

    private ColoredBlocks() {}
}
