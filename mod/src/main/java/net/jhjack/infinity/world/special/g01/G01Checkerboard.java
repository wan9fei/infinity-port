package net.jhjack.infinity.world.special.g01;

/**
 * The pure coordinate arithmetic of 20w14inf's {@code G01} ({@code /warp checkerboard}, id
 * {@code 741472677}).
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * // G01.Generator#fillFromNoise
 * for (int i = 0; i &lt; 8; i++) {                       // i = Y layer, 16 blocks tall
 *     int j = clearSign(chunkPos.x) ^ i ^ clearSign(chunkPos.z);
 *     Block[] family = ColoredBlocks.COLORED_BLOCKS[j % ColoredBlocks.COLORED_BLOCKS.length];
 *     for (k = 0..15) for (l = 0..15) for (i1 = 0..15) {
 *         int y  = 16 * i + l;                        // 0..127
 *         int k1 = k ^ y ^ i1;                        // colour index, &gt;= 0
 *         chunk.setBlockState(new BlockPos(k, y, i1), family[k1 % family.length]);
 *     }
 * }
 * private static int clearSign(int i) { return i &amp; 0x7FFFFFFF; }
 * </pre>
 *
 * <p>So the world is <b>8 layers of 16×16×16</b>, Y 0..127: the block at {@code (x, y, z)} uses the
 * dye family {@code clearSign(chunkX) ^ (y/16) ^ clearSign(chunkZ) mod 8} and the colour
 * {@code (x ^ y ^ z) mod 16}. That is the "16³ pattern tiles into a 128³ pattern" of the wiki,
 * expressed in world coordinates. Everything above Y=127 is air.
 *
 * <p>Kept free of Minecraft types on purpose: the formula is the load-bearing part and is unit
 * tested without a registry ({@code G01CheckerboardTest}).
 */
public final class G01Checkerboard {

    /** Blocks per layer in Y: each 16³ sub-pattern. */
    public static final int LAYER_HEIGHT = 16;
    /** Number of stacked layers: {@code for (int i = 0; i < 8; i++)}. */
    public static final int LAYERS = 8;
    /** Top of the pattern, exclusive: {@code Y 0..127}. */
    public static final int PATTERN_HEIGHT = LAYER_HEIGHT * LAYERS;

    /** {@code ColoredBlocks.COLORED_BLOCKS.length}: wool, carpet, glass, pane, terracotta, glazed, concrete, powder. */
    public static final int FAMILY_COUNT = 8;
    /** Vanilla's sixteen dye colours (the {@code % family.length} of the original). */
    public static final int COLOUR_COUNT = 16;

    /** Salt-free XOR mask of the original {@code j = clearSign(chunkX) ^ i ^ clearSign(chunkZ)}. */
    public static final int SIGN_MASK = 0x7FFFFFFF;

    private G01Checkerboard() {}

    /** The original {@code clearSign(i)}: strips the sign bit instead of negating. */
    public static int clearSign(int value) {
        return value & SIGN_MASK;
    }

    /** True for the Y range the generator fills ({@code 0..127}). */
    public static boolean inside(int y) {
        return y >= 0 && y < PATTERN_HEIGHT;
    }

    /** The layer index of a Y coordinate ({@code y / 16}, the original loop counter {@code i}). */
    public static int layer(int y) {
        return y / LAYER_HEIGHT;
    }

    /**
     * The dye family at {@code (chunkX, y, chunkZ)}, i.e. {@code j % 8} of the original.
     *
     * <p>Only the chunk coordinates and the layer matter: a whole 16³ cube is one block family.
     */
    public static int familyIndex(int chunkX, int y, int chunkZ) {
        int family = clearSign(chunkX) ^ layer(y) ^ clearSign(chunkZ);
        return family % FAMILY_COUNT;
    }

    /**
     * The colour index inside the family: {@code (x ^ y ^ z) & 15}.
     *
     * <p>Identical to the original {@code (k ^ y ^ i1) % 16} because {@code x}, {@code y} and
     * {@code z} share their low four bits with the chunk-local {@code k}, {@code y} and {@code i1},
     * and the XOR never goes negative.
     */
    public static int colourIndex(int x, int y, int z) {
        return (x ^ y ^ z) & (COLOUR_COUNT - 1);
    }
}
