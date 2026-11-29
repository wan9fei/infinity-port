package net.jhjack.infinity.world.special.g04;

/**
 * Geometry and constants of 20w14inf's {@code G04} — {@code /warp ant}
 * (id {@link net.jhjack.infinity.world.special.SpecialDimensionIds#G04}), as pure Java.
 *
 * <h2>Original (1.16, deobfuscated {@code G04.Generator})</h2>
 * <pre>
 * fillFromNoise: every chunk gets one layer of WHITE_CONCRETE at y = 0
 *                chunk (0, 0) additionally gets
 *                  - an ANT block at (0, 1, 0), first tick scheduled 100 ticks later
 *                  - an ACACIA_WALL_SIGN at (0, 3, 0), line 1 = "PATIENCE"
 * getSpawnHeight(): 30
 * </pre>
 *
 * <p>The plane is at {@code y = 0} in every chunk (the world is otherwise void), the ant stands
 * directly on it ({@code SURFACE_Y + 1}) and the sign floats two blocks above the ant. The original
 * {@code setMessage(1, …)} writes the <b>second</b> sign line, hence {@link #SIGN_LINE} = 1.
 *
 * <p>No Minecraft types are imported: {@code G04LayoutTest} verifies the coordinates without a
 * bootstrap.
 */
public final class G04Layout {

    /** 1.16 world bottom of this dimension. */
    public static final int MIN_Y = 0;

    /** 1.16 world height of this dimension ({@code minY = 0}, 256 blocks). */
    public static final int GEN_DEPTH = 256;

    /** {@code getSpawnHeight()} of the original generator. */
    public static final int SPAWN_HEIGHT = 30;

    /** {@code chunkaccess.setBlockState(.., 0, j, ..) : WHITE_CONCRETE} — the only terrain layer. */
    public static final int SURFACE_Y = 0;

    /** The single ant block: {@code setBlockState(.., 0, 1, 0 ..)}. */
    public static final int ANT_X = 0;
    public static final int ANT_Y = SURFACE_Y + 1;
    public static final int ANT_Z = 0;

    /** {@code getBlockTicks().scheduleTick(pos, Blocks.ANT, 100)}: the first Langton step. */
    public static final int ANT_FIRST_DELAY_TICKS = 100;

    /** The floating acacia sign: {@code setBlockState(.., 0, 3, 0 ..)}. */
    public static final int SIGN_X = 0;
    public static final int SIGN_Y = 3;
    public static final int SIGN_Z = 0;

    /** {@code signblockentity.setMessage(1, new TextComponent("PATIENCE"))}. */
    public static final int SIGN_LINE = 1;

    /** Text of that line. */
    public static final String SIGN_TEXT = "PATIENCE";

    /** Only chunk (0, 0) carries the ant and the sign. */
    public static final int DECORATED_CHUNK_X = 0;
    public static final int DECORATED_CHUNK_Z = 0;

    /** Arrival point: feet on the concrete plane, where the ant starts. */
    public static final int SPAWN_X = 0;
    public static final int SPAWN_Y = SURFACE_Y + 1;
    public static final int SPAWN_Z = 0;

    private G04Layout() {}

    /** True for the chunk that gets the ant and the sign. */
    public static boolean isDecoratedChunk(int chunkX, int chunkZ) {
        return chunkX == DECORATED_CHUNK_X && chunkZ == DECORATED_CHUNK_Z;
    }

    /** True for the y level of the concrete plane. */
    public static boolean isSurfaceY(int y) {
        return y == SURFACE_Y;
    }

    /** The four sign lines of the floating sign, with {@link #SIGN_TEXT} on {@link #SIGN_LINE}. */
    public static String[] signLines() {
        String[] lines = new String[] {"", "", "", ""};
        lines[SIGN_LINE] = SIGN_TEXT;
        return lines;
    }
}
