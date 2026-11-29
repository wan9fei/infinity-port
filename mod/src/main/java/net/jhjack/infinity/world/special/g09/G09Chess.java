package net.jhjack.infinity.world.special.g09;

/**
 * The 3-D checkerboard rule of 20w14inf's {@code G09} — {@code /warp chess}
 * (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G09}), as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G09})</h2>
 * <pre>
 * private static final Vector3f WHITE = new Vector3f(1, 1, 1);
 * private static final Vector3f BLACK = new Vector3f(0, 0, 0);
 *
 * static Vector3f getColor(BlockPos pos) {
 *     return ((pos.getX() ^ pos.getY() ^ pos.getZ()) &amp; 1) == 0 ? WHITE : BLACK;
 * }
 * getExtraTint(state, pos)   -&gt; getColor(pos)
 * getEntityExtraTint(entity) -&gt; getColor(entity.blockPosition())
 * </pre>
 *
 * <p>The parity of the XOR of the three low bits is the parity of {@code x + y + z} (the low bit of a
 * sum is the XOR of the low bits), so this is the familiar 3-D chessboard: every face-neighbour of a
 * cell has the opposite colour. It is purely visual — the original claims no gameplay behaviour, and
 * neither does the port.
 *
 * <p>No Minecraft types are imported, so {@code G09ChessTest} runs on a bare JVM.
 */
public final class G09Chess {

    /** {@code G09.WHITE} as the opaque ARGB multiplier the render hooks apply. */
    public static final int WHITE = 0xFFFFFFFF;
    /** {@code G09.BLACK}. */
    public static final int BLACK = 0xFF000000;

    private G09Chess() {}

    /**
     * {@code ((x ^ y ^ z) & 1) != 0}: the cell is rendered black.
     *
     * <p>Works for negative coordinates too: 26.3's {@code &} on signed ints keeps the low bit, and
     * Java's {@code ^}/{@code &} are two's-complement-safe, exactly like the 1.16 original.
     */
    public static boolean isBlack(int x, int y, int z) {
        return ((x ^ y ^ z) & 1) != 0;
    }

    /** The same cell colour expressed as {@code (x + y + z) & 1}, for the fidelity test. */
    public static boolean isBlackBySum(int x, int y, int z) {
        return ((x + y + z) & 1) != 0;
    }

    /** The opaque ARGB multiplier of a cell. */
    public static int argb(int x, int y, int z) {
        return isBlack(x, y, z) ? BLACK : WHITE;
    }

    /** {@code "black"} / {@code "white"} for logs. */
    public static String describe(int x, int y, int z) {
        return isBlack(x, y, z) ? "black" : "white";
    }
}
