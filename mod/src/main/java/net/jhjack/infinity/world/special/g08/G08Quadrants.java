package net.jhjack.infinity.world.special.g08;

/**
 * The four-quadrant colour rule of 20w14inf's {@code G08} — {@code /warp colors}
 * (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G08}), as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G08})</h2>
 * <pre>
 * private static final Vector3f GREEN  = new Vector3f(s(129), s(185), s(0));
 * private static final Vector3f YELLOW = new Vector3f(s(255), s(185), s(2));
 * private static final Vector3f BLUE   = new Vector3f(s(1),   s(164), s(239));
 * private static final Vector3f RED    = new Vector3f(s(244), s(78),  s(36));
 *
 * static Vector3f getQuadrantColor(BlockPos pos) {
 *     if (pos.getX() &lt; 0) return pos.getZ() &gt; 0 ? GREEN : YELLOW;
 *     return pos.getZ() &gt; 0 ? RED : BLUE;
 * }
 * getExtraTint(state, pos)      -&gt; getQuadrantColor(pos)
 * getEntityExtraTint(entity)    -&gt; getQuadrantColor(entity.blockPosition())
 * </pre>
 *
 * <p>So the colours are a <b>vertex-colour multiplier</b>, quadrant by quadrant, centred on the
 * origin — the Microsoft-logo layout: red {@code +X+Z}, blue {@code +X-Z}, green {@code -X+Z},
 * yellow {@code -X-Z}. On an axis the original's {@code x &lt; 0} / {@code z &gt; 0} tests give
 * red for {@code (0, +z)}, blue for {@code (0, -z)} and {@code (0, 0)}, green for {@code (-x, +z)},
 * yellow for {@code (-x, 0)}; those ties are reproduced exactly.
 *
 * <p><b>Colour fidelity note.</b> The wiki/research tables quote the official brand hex values
 * ({@link #BRAND_RED} etc.: {@code #F65314}, {@code #00A1F1}, {@code #7CBB00}, {@code #FFBB00}),
 * while the 20w14 bytecode multiplies by the slightly different triples in
 * {@link #RED}, {@link #BLUE}, {@link #GREEN}, {@link #YELLOW}. The port uses the bytecode values
 * (that is what the client actually rendered); the brand constants are kept so the difference
 * (up to 16/255 per channel — the blue channel of the red/blue tints) is documented and tested rather
 * than silently "corrected".
 *
 * <p>The original also darkened fluids in the green/blue quadrants (water and lava are blue-ish
 * textures, so a green/blue multiplier cuts their blue channel). 26.3 renders fluids outside
 * {@code ModelBlockRenderer}, and this batch's hook deliberately only covers block and entity
 * vertex colours — see {@code BATCH-C-REPORT.md}.
 */
public final class G08Quadrants {

    /** The four quadrants, in the order the original evaluates them. */
    public enum Quadrant {
        RED,
        BLUE,
        GREEN,
        YELLOW
    }

    /** {@code G08.RED} = {@code (244, 78, 36)}. */
    public static final int RED = 0xF44E24;
    /** {@code G08.BLUE} = {@code (1, 164, 239)}. */
    public static final int BLUE = 0x01A4EF;
    /** {@code G08.GREEN} = {@code (129, 185, 0)}. */
    public static final int GREEN = 0x81B900;
    /** {@code G08.YELLOW} = {@code (255, 185, 2)}. */
    public static final int YELLOW = 0xFFB902;

    /** Official Microsoft-logo red quoted by the research notes ({@code #F65314}). */
    public static final int BRAND_RED = 0xF65314;
    /** Official Microsoft-logo blue quoted by the research notes ({@code #00A1F1}). */
    public static final int BRAND_BLUE = 0x00A1F1;
    /** Official Microsoft-logo green quoted by the research notes ({@code #7CBB00}). */
    public static final int BRAND_GREEN = 0x7CBB00;
    /** Official Microsoft-logo yellow quoted by the research notes ({@code #FFBB00}). */
    public static final int BRAND_YELLOW = 0xFFBB00;

    /** {@code 1.0F} as the byte the render path multiplies by. */
    private static final int OPAQUE = 0xFF000000;

    private G08Quadrants() {}

    /**
     * {@code G08.getQuadrantColor(BlockPos)}: the quadrant of a block or entity position.
     *
     * @param x block x (any int, including negatives)
     * @param z block z (any int, including negatives)
     * @return the quadrant, never {@code null}
     */
    public static Quadrant quadrant(int x, int z) {
        if (x < 0) {
            return z > 0 ? Quadrant.GREEN : Quadrant.YELLOW;
        }
        return z > 0 ? Quadrant.RED : Quadrant.BLUE;
    }

    /** The quadrant's RGB triple ({@code 0xRRGGBB}) as the original's {@code Vector3f}. */
    public static int rgb(Quadrant quadrant) {
        return switch (quadrant) {
            case RED -> RED;
            case BLUE -> BLUE;
            case GREEN -> GREEN;
            case YELLOW -> YELLOW;
        };
    }

    /** The RGB triple of the quadrant containing {@code (x, z)}. */
    public static int rgb(int x, int z) {
        return rgb(quadrant(x, z));
    }

    /** The opaque ARGB multiplier the render hooks apply at {@code (x, z)}. */
    public static int argb(int x, int z) {
        return OPAQUE | rgb(x, z);
    }

    /** {@code "red #f44e24"} etc., for logs and the report. */
    public static String describe(Quadrant quadrant) {
        return name(quadrant) + " #" + String.format(java.util.Locale.ROOT, "%06x", rgb(quadrant));
    }

    /** Lower-case name of a quadrant ({@code "red"}, {@code "blue"}, …). */
    public static String name(Quadrant quadrant) {
        return switch (quadrant) {
            case RED -> "red";
            case BLUE -> "blue";
            case GREEN -> "green";
            case YELLOW -> "yellow";
        };
    }
}
