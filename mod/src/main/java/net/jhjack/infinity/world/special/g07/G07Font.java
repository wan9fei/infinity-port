package net.jhjack.infinity.world.special.g07;

/**
 * The 8x8 bitmap font 20w14inf uses to print its credits with {@code CharFeature}.
 *
 * <h2>Original data</h2>
 * 20w14 shipped two extra assets in the jar root, next to the game's own
 * {@code assets/minecraft/texts/credits.txt}:
 *
 * <ul>
 *   <li>{@code /credits.txt} (8258 bytes, 428 lines) - the text G07 prints;</li>
 *   <li>{@code /chars.bin} (8640 bytes) - {@code char(2, big endian) + 8 glyph bytes} records,
 *       read by {@code CharConfiguration#createContents()} and rendered by
 *       {@code CharFeature#place}: row {@code i} is {@code abyte[i]}, bit {@code 128} is the
 *       westernmost pixel of that row, row 0 is the northernmost one.</li>
 * </ul>
 *
 * <p>The port may only add files under {@code world/special/gNN/**} (batch A rules), so the
 * subset of the two assets G07 actually needs is embedded here instead of being loaded from
 * the classpath: only the 73 characters that occur in the credits are kept.
 * {@code chars.bin} holds 864 records (821 distinct characters); the rest of the font - and
 * the {@code U+FFFD} replacement glyph, which is absent from that file - is not needed.
 * Unknown characters are skipped, exactly like the original's
 * {@code getBytes() => null => CharFeature.place() => false}.
 */
final class G07Font {

    /** One glyph = 8 rows of 8 pixels, most significant bit = west. */
    public static final int GLYPH_BYTES = 8;
    /** Bits per glyph row: the original tests {@code 128, 64, ... 1}. */
    public static final int GLYPH_WIDTH = 8;
    /** Pixels per glyph column: {@code for (int i = 0; i < 8; i++)} in {@code CharFeature}. */
    public static final int GLYPH_HEIGHT = 8;

    /** The supported characters, in code-point order (see the class comment). */
    private static final String CHARS =
            " \"'()-./3=ABCDEFGHIJKLMNOPRSTUVWXYZabcdefghijklmnopqrstuvwxyz\u00c4\u00c5\u00d6\u00e1\u00e4\u00e5\u00e8\u00e9\u00eb\u00f3\u00f6\u2019";

    /** Two hex digits per glyph byte, {@link #GLYPH_BYTES} bytes per {@link #CHARS} entry. */
    private static final String HEX =
            "0000000000000000a0a0000000000000808000000000000020408080804020008040202020408000000000f8000000000000000000008000081010204040800070880830088870000000f80000f800007088f88888888800f088f0888888f0007088808080887000f08888888888f000f880e0808080f800f880e0808080800078809888888870008888f88888888800e04040404040e00008080808088870008890e09088888800808080808080f80088d8a8888888880088c8a898888888007088888888887000f088f08080808000f088f088888888007880700808887000f8202020202020008888888888887000888888885050200088888888a8d8880088502050888888008850202020202000f80810204080f80000007008788878008080b0c88888f0000000708880887000080868988888780000007088f88078003040f0404040400000007888887808f08080b0c88888880080008080808080000800080808888870808090a0c0a0900080808080808040000000d0a8a88888000000f0888888880000007088888870000000b0c888f0808000006898887808080000b0c880808000000078807008f0004040e040404020000000888888887800000088888850200000008888a8a87800000088502050880000008888887808f00000f8102040f800887088f88888880020007088f88888008870888888887000180070087888780050007008788878002000700878887800c0007088f880780018007088f880780050007088f8807800180070888888700050007088888870004040800000000000";

    /** Decoded once: {@code glyphs[i]} belongs to {@code CHARS.charAt(i)}. */
    private static final byte[][] GLYPHS = decode();

    private G07Font() {}

    private static byte[][] decode() {
        byte[][] glyphs = new byte[CHARS.length()][GLYPH_BYTES];
        for (int index = 0; index < glyphs.length; index++) {
            int base = index * GLYPH_BYTES * 2;
            for (int i = 0; i < GLYPH_BYTES; i++) {
                glyphs[index][i] =
                        (byte) Integer.parseInt(HEX.substring(base + i * 2, base + i * 2 + 2), 16);
            }
        }
        return glyphs;
    }

    /** The glyph rows of {@code c}, or {@code null} when the font has no such character. */
    public static byte[] glyph(char c) {
        int index = CHARS.indexOf(c);
        return index < 0 ? null : GLYPHS[index];
    }

    /**
     * True when the pixel of {@code c} at {@code (row, col)} is set.
     *
     * <p>{@code col} counts from the west edge, i.e. from bit {@code 128} down to bit {@code 1},
     * exactly the order {@code CharFeature#addPixel} uses. A character outside the font has no
     * lit pixel: the original's {@code getBytes()} returns {@code null} then and
     * {@code CharFeature.place()} places nothing.
     */
    public static boolean isLit(char c, int row, int col) {
        if (row < 0 || row >= GLYPH_HEIGHT || col < 0 || col >= GLYPH_WIDTH) {
            return false;
        }
        byte[] glyph = glyph(c);
        return glyph != null && ((glyph[row] >> (GLYPH_WIDTH - 1 - col)) & 1) != 0;
    }

    /** Number of characters the embedded font covers. */
    public static int size() {
        return CHARS.length();
    }
}
