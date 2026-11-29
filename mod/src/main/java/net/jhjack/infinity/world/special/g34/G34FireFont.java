package net.jhjack.infinity.world.special.g34;

/**
 * The 8×8 bitmap font of 20w14inf's {@code G34} ({@code /warp message}, id
 * {@code 2003598857}) plus the block-coordinate formulas the original uses to stamp it out of fire.
 *
 * <h2>Original (1.16, deobfuscated)</h2>
 * <pre>
 * class G34.Generator extends ChunkGenerator&lt;NoneGeneratorSettings&gt; {
 *     private static final BlockState STATE = Blocks.FIRE.defaultBlockState()
 *             .setValue(FireBlock.NORTH, true).setValue(FireBlock.SOUTH, true)
 *             .setValue(FireBlock.EAST, true).setValue(FireBlock.WEST, true)
 *             .setValue(FireBlock.UP, true);
 *     void fillFromNoise(..) { if (chunk.getPos().z == 0) printChar(chunk, chunk.getPos().x); }
 *     private void printChar(ChunkAccess chunk, int index) {
 *         if (index &lt; 0 || index &gt;= " We apologise for the inconvenience.".length()) return;
 *         char c = " We apologise for the inconvenience.".charAt(index);
 *         CharFeature.place(BlockPos.ZERO, new CharConfiguration(provider, c, IDENTITY), pos -&gt; {
 *             chunk.setBlockState(new BlockPos(2*pos.u()+0, 2*pos.v()+100, 2*pos.w()+0), STATE);
 *             ... 8 corners of a 2×2×2 cube ...
 *         });
 *     }
 * }
 * </pre>
 * {@code CharFeature} walks the glyph row by row ({@code blockpos.move(DOWN, i)}) and, inside a row,
 * column by column ({@code move(EAST)}), testing the row byte from {@code 0x80} down to {@code 0x01}.
 * With {@code OctahedralGroup.IDENTITY} that means:
 *
 * <ul>
 *   <li>glyph row {@code r} (0 = top) → {@code v = -r} → world {@code y = 100 - 2r} and
 *       {@code y = 101 - 2r};</li>
 *   <li>glyph column {@code c} (0 = left) → {@code u = c} → world {@code x = 2c} and {@code 2c + 1},
 *       offset by {@code 16} per character because one character is one chunk ({@code x = 16 * index});
 *       </li>
 *   <li>the plane is the {@code z = 0..1} slab of the {@code z = 0} chunk row ({@code w = 0}).</li>
 * </ul>
 *
 * So every lit pixel becomes a solid 2×2×2 cube of fire; a character occupies exactly one 16-wide
 * chunk, and the whole message spans chunks {@code x = 0..35} of that row. The message is 36
 * characters long, has 361 lit pixels and therefore 2888 fire blocks, occupying
 * {@code x = 0..575}, {@code y = 86..101}, {@code z = 0..1}.
 *
 * <h2>Font data</h2>
 * 20w14 stores the glyphs in {@code /chars.bin} (864 records of {@code 2-byte BE char + 8 row bytes}).
 * {@code CharFeature} uses the <b>last</b> record of a character, which is the legible one; the eight
 * bytes below are those records for ASCII {@code 0x20..0x7E}, transcribed verbatim from the snapshot's
 * jar ({@code reference/20w14-orig.jar!/chars.bin}) so the message is bit-identical to 20w14.
 * All 95 printable ASCII characters are present in the snapshot's font.
 *
 * <p>The font is left aligned (glyphs use columns 0..4 plus the odd descender) and rows are top-down,
 * which is why {@link #rowBits(char, int)} returns the byte for a row and bit {@code 0x80} is the
 * leftmost column.
 *
 * <p>Pure data and arithmetic: no level, no registry, no {@code Blocks}, so the layout can be unit
 * tested without a Minecraft bootstrap.
 */
public final class G34FireFont {

    /** The exact string of {@code G34.printChar}. */
    public static final String MESSAGE = " We apologise for the inconvenience.";

    /** One character per chunk, in the {@code z = 0} chunk row. */
    public static final int MESSAGE_CHUNKS = MESSAGE.length();

    /** {@code 2 * v + 100}: the y of glyph row 0 (row {@code r} sits at {@code 100 - 2r}). */
    public static final int BASE_Y = 100;

    /** Each font pixel is a 2×2×2 cube: {@code 2 * u}, {@code 2 * v}, {@code 2 * w}. */
    public static final int PIXEL_SCALE = 2;

    /** Glyph height in font pixels (one byte per row). */
    public static final int GLYPH_ROWS = 8;
    /** Glyph width in font pixels (bits of a row byte). */
    public static final int GLYPH_COLS = 8;
    /** Blocks per character: {@code 8 px * 2 blocks} - exactly one chunk. */
    public static final int CHUNK_WIDTH = GLYPH_COLS * PIXEL_SCALE;

    /** First printable ASCII character of the table. */
    public static final char FIRST_CHAR = 0x20;
    /** Last printable ASCII character of the table. */
    public static final char LAST_CHAR = 0x7E;

    /** The slab of the text: {@code z = 0..1}. */
    public static final int PLANE_Z = 0;
    /** Chunk row of the text: only {@code z = 0} chunks carry a character. */
    public static final int PLANE_CHUNK_Z = 0;

    /** Lit pixels of {@link #MESSAGE}: 361. */
    public static final int MESSAGE_PIXELS = 361;
    /** Fire blocks of {@link #MESSAGE}: 8 per lit pixel. */
    public static final int MESSAGE_FIRE_BLOCKS = MESSAGE_PIXELS * 8;

    /**
     * ASCII {@code 0x20..0x7E}, one {@code long} per character, row 0 in the most significant byte so
     * that {@code (glyph >>> (8 * (7 - row))) & 0xFF} is the row byte.
     */
    private static final long[] GLYPHS = {
            0x0000000000000000L, 0x8080808080008000L, 0xA0A0000000000000L, 0x5050F850F8505000L,
            0x2078807008F02000L, 0x8890102040488800L, 0x20502068B0906800L, 0x8080000000000000L,
            0x2040808080402000L, 0x8040202020408000L, 0xA040A00000000000L, 0x002020F820200000L,
            0x0000000000008080L, 0x000000F800000000L, 0x0000000000008000L, 0x0810102040408000L,
            0x708898A8C8887000L, 0x206020202020F800L, 0x708808304088F800L, 0x7088083008887000L,
            0x18284888F8080800L, 0xF880F00808887000L, 0x304080F088887000L, 0xF888081020202000L,
            0x7088887088887000L, 0x7088887808106000L, 0x0000800000008000L, 0x0000800000008080L,
            0x1020408040201000L, 0x0000F80000F80000L, 0x8040201020408000L, 0x7088081020002000L,
            0x007884B4A4BC8078L, 0x7088F88888888800L, 0xF088F0888888F000L, 0x7088808080887000L,
            0xF08888888888F000L, 0xF880E0808080F800L, 0xF880E08080808000L, 0x7880988888887000L,
            0x8888F88888888800L, 0xE04040404040E000L, 0x0808080808887000L, 0x8890E09088888800L,
            0x808080808080F800L, 0x88D8A88888888800L, 0x88C8A89888888800L, 0x7088888888887000L,
            0xF088F08080808000L, 0x7088888888906800L, 0xF088F08888888800L, 0x7880700808887000L,
            0xF820202020202000L, 0x8888888888887000L, 0x8888888850502000L, 0x88888888A8D88800L,
            0x8850205088888800L, 0x8850202020202000L, 0xF80810204080F800L, 0xE08080808080E000L,
            0x8040402010100800L, 0xE02020202020E000L, 0x2050880000000000L, 0x00000000000000F8L,
            0x8040000000000000L, 0x0000700878887800L, 0x8080B0C88888F000L, 0x0000708880887000L,
            0x0808689888887800L, 0x00007088F8807800L, 0x3040F04040404000L, 0x00007888887808F0L,
            0x8080B0C888888800L, 0x8000808080808000L, 0x0800080808888870L, 0x808090A0C0A09000L,
            0x8080808080804000L, 0x0000D0A8A8888800L, 0x0000F08888888800L, 0x0000708888887000L,
            0x0000B0C888F08080L, 0x0000689888780808L, 0x0000B0C880808000L, 0x000078807008F000L,
            0x4040E04040402000L, 0x0000888888887800L, 0x0000888888502000L, 0x00008888A8A87800L,
            0x0000885020508800L, 0x00008888887808F0L, 0x0000F8102040F800L, 0x2040408040402000L,
            0x8080808080808000L, 0x8040402040408000L, 0x6498000000000000L,
    };

    private G34FireFont() {}

    // ---------------------------------------------------------------------------------------
    // Font
    // ---------------------------------------------------------------------------------------

    /** True when {@code ch} has a glyph in the snapshot's font (printable ASCII). */
    public static boolean hasGlyph(char ch) {
        return ch >= FIRST_CHAR && ch <= LAST_CHAR;
    }

    /** The 64-bit glyph of {@code ch} (row 0 in the high byte); blank for characters outside the table. */
    public static long glyph(char ch) {
        return hasGlyph(ch) ? GLYPHS[ch - FIRST_CHAR] : 0L;
    }

    /** The byte of glyph row {@code row} (0 = top), bits {@code 0x80 | 0x40 | ...} left to right. */
    public static int rowBits(char ch, int row) {
        if (row < 0 || row >= GLYPH_ROWS) {
            throw new IndexOutOfBoundsException("glyph row " + row + " outside 0..7");
        }
        return (int) ((glyph(ch) >>> (8 * (GLYPH_ROWS - 1 - row))) & 0xFFL);
    }

    /** True when the pixel at ({@code row}, {@code col}) is lit; {@code col 0} is the leftmost. */
    public static boolean pixel(char ch, int row, int col) {
        if (col < 0 || col >= GLYPH_COLS) {
            throw new IndexOutOfBoundsException("glyph column " + col + " outside 0..7");
        }
        return (rowBits(ch, row) & (0x80 >>> col)) != 0;
    }

    /** Lit pixels of one character. */
    public static int pixelCount(char ch) {
        return Long.bitCount(glyph(ch));
    }

    /** Lit pixels of the whole {@link #MESSAGE}. */
    public static int messagePixels() {
        int total = 0;
        for (int i = 0; i < MESSAGE.length(); i++) {
            total += pixelCount(MESSAGE.charAt(i));
        }
        return total;
    }

    /** {@code MESSAGE.charAt(index)}, with the same bounds rule as the original's {@code printChar}. */
    public static boolean hasCharAt(int index) {
        return index >= 0 && index < MESSAGE.length();
    }

    // ---------------------------------------------------------------------------------------
    // Block coordinates
    // ---------------------------------------------------------------------------------------

    /** True when the chunk at ({@code chunkX}, {@code chunkZ}) carries the character {@code chunkX}. */
    public static boolean isTextChunk(int chunkX, int chunkZ) {
        return chunkZ == PLANE_CHUNK_Z && hasCharAt(chunkX);
    }

    /** The x of the left half of pixel ({@code charIndex}, {@code col}): {@code 16*i + 2*c}. */
    public static int pixelX(int charIndex, int col) {
        return CHUNK_WIDTH * charIndex + PIXEL_SCALE * col;
    }

    /** The y of the lower half of glyph row {@code row}: {@code 100 - 2*r}. */
    public static int pixelY(int row) {
        return BASE_Y - PIXEL_SCALE * row;
    }

    /** The z of the front half of the text plane: always {@link #PLANE_Z}. */
    public static int pixelZ() {
        return PLANE_Z;
    }

    /** The lowest fire block of the text (glyph row 7). */
    public static int minY() {
        return pixelY(GLYPH_ROWS - 1);
    }

    /** One past the highest fire block of the text (glyph row 0 plus its 2-block extent). */
    public static int maxY() {
        return pixelY(0) + PIXEL_SCALE - 1;
    }

    /** The lowest fire block x of the message. */
    public static int minX() {
        return pixelX(0, 0);
    }

    /** One past the highest fire block x of the message. */
    public static int maxX() {
        return pixelX(MESSAGE.length() - 1, GLYPH_COLS - 1) + PIXEL_SCALE - 1;
    }
}
