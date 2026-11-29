package net.jhjack.infinity.world.special.g27;

/**
 * The pure logic of 20w14inf's {@code G27} ({@code /warp patterns}, id {@code 661885389}): every
 * 7×7 cell is a black/white concrete bitmap of a binary counter, and the whole world is a solid
 * 256-block-high block of them with a one-block grid of air shafts.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * // G27.Generator#fillFromNoise: four 8x8 cells per chunk, fillPattern(chunk, pos, i, j)
 * private void fillPattern(ChunkAccess chunk, ChunkPos pos, int i, int j) {
 *    int k  = 8388607;
 *    long l = (pos.x * 2L + i &amp; 8388607L) &lt;&lt; 31 | (pos.z * 2L + j &amp; 8388607L) &lt;&lt; 8;
 *    BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState();
 *    BlockState black = Blocks.BLACK_CONCRETE.defaultBlockState();
 *    for (int y = 0; y &lt; 256; y++) {           // y is the *world* Y, 0..255
 *       long value = l | y;
 *       for (int k1 = 0; k1 &lt; 7; k1++) {       // x inside the cell, 0..6
 *          for (int l1 = 0; l1 &lt; 7; l1++) {    // z inside the cell, 0..6
 *             boolean flag = (value &amp; 1L) != 0L;
 *             value &gt;&gt;= 1;
 *             chunk.setBlockState(pos.set(k1 + i * 8, y, l1 + j * 8), flag ? white : black);
 *          }
 *       }
 *    }
 * }
 * </pre>
 *
 * <p>So the 49 bits a cell shows at layer {@code y} are the low 49 bits of the 54-bit number
 * {@code (cellX & 0x7FFFFF) << 31 | (cellZ & 0x7FFFFF) << 8 | y}, read least-significant-bit first,
 * row by row ({@code bit index = k * 7 + l}). The cell's 8th row/column (index 7) is never written:
 * that is the one-block air grid that separates the cells.
 *
 * <h2>What that implies (and what the wiki means)</h2>
 * <ul>
 *   <li>"adjacent cells differ by one" — consecutive Y layers are consecutive counter values, so
 *       layer {@code y+1} differs from {@code y} by a single counter step (one flipped pixel, plus
 *       the carries of a binary count);</li>
 *   <li>"repeats along X every 2,097,152 blocks" — the pattern reads bits 0..48, the X field starts
 *       at bit 31, so only its low 18 bits are visible; one cell is 8 blocks wide and
 *       {@code 2^18 * 8 = 2^21 = 2,097,152}. The Z field (bits 8..30) is fully visible, so Z repeats
 *       every {@code 2^23 * 8 = 2^26} blocks, and Y every 256.</li>
 * </ul>
 */
public final class G27Patterns {

    /** One cell is 8×8, of which the original fills 7×7. */
    public static final int CELL_BLOCKS = 8;
    /** {@code for (int k1 = 0; k1 < 7; k1++)}: the bitmap is 7×7. */
    public static final int PATTERN_SIZE = 7;
    /** 7×7 = 49 bits of the counter are visible. */
    public static final int VISIBLE_BITS = PATTERN_SIZE * PATTERN_SIZE;
    /** {@code for (int i1 = 0; i1 < 256; i1++)}: the full 1.16 world height. */
    public static final int Y_LAYERS = 256;

    /** {@code & 8388607L} of both cell coordinates: 23 bits. */
    public static final int CELL_MASK = 0x7FFFFF;
    /** {@code &lt;&lt; 31}: where the X field starts. */
    public static final int X_SHIFT = 31;
    /** {@code &lt;&lt; 8}: where the Z field starts. */
    public static final int Z_SHIFT = 8;

    /** Bits of the cell mask ({@code 0x7FFFFF}). */
    public static final int CELL_MASK_BITS = 23;
    /** Visible bits of the X field: bits 31..48 of the 49-bit pattern, so only 18 of its 23 bits. */
    public static final int VISIBLE_X_BITS = VISIBLE_BITS - X_SHIFT;
    /** Visible bits of the Z field: bits 8..30, i.e. all 23 of them. */
    public static final int VISIBLE_Z_BITS = X_SHIFT - Z_SHIFT;

    /** X repeats every {@code 2^18} cells. */
    public static final int X_CELL_PERIOD = 1 << VISIBLE_X_BITS;
    /** Z repeats every {@code 2^23} cells. */
    public static final int Z_CELL_PERIOD = 1 << VISIBLE_Z_BITS;
    /** X repeats every {@code 2^21 = 2,097,152} blocks — the number the wiki quotes. */
    public static final int X_BLOCK_PERIOD = X_CELL_PERIOD * CELL_BLOCKS;
    /** Z repeats every {@code 2^26} blocks. */
    public static final int Z_BLOCK_PERIOD = Z_CELL_PERIOD * CELL_BLOCKS;
    /** Y repeats every 256 blocks (it is a full byte of the counter). */
    public static final int Y_PERIOD = Y_LAYERS;

    private G27Patterns() {}

    /** True for the unwritten 8th row/column of a cell (the air grid). */
    public static boolean isGap(int k, int l) {
        return k >= PATTERN_SIZE || l >= PATTERN_SIZE;
    }

    /** The 54-bit counter value of a cell at layer {@code y} ({@code l | i1} in the original). */
    public static long patternValue(int cellX, int cellZ, int y) {
        long x = ((long) cellX) & CELL_MASK;
        long z = ((long) cellZ) & CELL_MASK;
        return (x << X_SHIFT) | (z << Z_SHIFT) | ((long) y & 0xFFL);
    }

    /** The bit index of pixel {@code (k, l)} in {@link #patternValue}: {@code k * 7 + l}. */
    public static int bitIndex(int k, int l) {
        return k * PATTERN_SIZE + l;
    }

    /**
     * True when {@code (k, l)} of the cell {@code (cellX, cellZ)} is white at layer {@code y}.
     *
     * <p>{@code false} (black) outside the 7×7 area, which is also how the air grid behaves — the
     * generator skips those positions entirely.
     */
    public static boolean isWhite(int cellX, int cellZ, int y, int k, int l) {
        if (isGap(k, l) || k < 0 || l < 0) {
            return false;
        }
        return ((patternValue(cellX, cellZ, y) >>> bitIndex(k, l)) & 1L) != 0L;
    }

    /** The number of white pixels of a cell at layer {@code y} (0..49). */
    public static int whiteCount(int cellX, int cellZ, int y) {
        return Long.bitCount(patternValue(cellX, cellZ, y) & ((1L << VISIBLE_BITS) - 1L));
    }

    /** The 7×7 bitmap of a cell at layer {@code y}, row-major ({@code index = k * 7 + l}). */
    public static boolean[] pattern(int cellX, int cellZ, int y) {
        boolean[] pixels = new boolean[VISIBLE_BITS];
        long value = patternValue(cellX, cellZ, y);
        for (int index = 0; index < VISIBLE_BITS; index++) {
            pixels[index] = ((value >>> index) & 1L) != 0L;
        }
        return pixels;
    }
}
