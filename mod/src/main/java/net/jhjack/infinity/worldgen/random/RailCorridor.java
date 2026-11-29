package net.jhjack.infinity.worldgen.random;

/**
 * Pure geometry of the M42-G <b>rail corridor sample</b> ({@code /infinity test rails}): an endless
 * three-track cobblestone tunnel along the +X axis.
 *
 * <p>The motif ("three rails" / "an absurdly long cobblestone tunnel with a minecart") is a
 * <b>public idea</b> from the Oldcraft research report (102 §5.2). This implementation is original:
 * the cross-section, spacing constants, deterministic rail breaks and the periodic switch station
 * are chosen here, no layout/names/text were copied.
 *
 * <h2>Shape</h2>
 *
 * <p>Everything is a pure function of the world X (along the tunnel) and world Y/Z (the
 * cross-section). Every chunk writes only the tunnel band, so the rest of the world is air/void. The
 * geometry is deliberately <b>static</b>: no minecart entities, no ores, no structures.
 *
 * <pre>
 * normal cross-section (z = -6..6, y = 63..69)      station cross-section (every 512 blocks)
 *   y=69  CCCCCCCCCCCCC                                y=72  CCCCCCCCCCCCCCCCCCCCC
 *   y=68  C.....L.....C   L = sea lantern (x % 16)     y=71  C.......G...G.......C
 *   y=67  C...........C   rails at z=-3, 0, +3         y=70  C...................C
 *   y=64  C.=.=...=.=.C   (middle rail missing in     y=69  C...................C
 *   y=63  CCCCCCCCCCCCC     the deterministic breaks)  y=63  BBBBBBBBBBBBBBBBBBBBB   B = stone bricks
 * </pre>
 *
 * <p>The whole corridor also has a one-block bedrock floor at the world bottom so a player who breaks
 * the tunnel floor lands on something instead of falling out of the world.
 */
public final class RailCorridor {

    /** Inside floor Y (the rail support layer is {@code FLOOR_Y}, the rails themselves one above). */
    public static final int FLOOR_Y = 63;

    /** Y of the three rails (one above the cobblestone floor). */
    public static final int RAIL_Y = FLOOR_Y + 1;

    /** Half width of a normal tunnel cross-section, in blocks ({@code z = -6..6}). */
    public static final int HALF_WIDTH = 6;

    /** Ceiling Y of a normal tunnel cross-section (inclusive). */
    public static final int CEILING_Y = 69;

    /** Z offsets of the three parallel tracks inside a normal cross-section. */
    public static final int[] RAIL_Z = {-3, 0, 3};

    /** Number of parallel tracks (constant 3, the "三轨" motif). */
    public static final int RAIL_COUNT = 3;

    /** Deterministic break period along X: the central track is missing for two blocks. */
    public static final int RAIL_BREAK_SPACING = 96;

    /** Length of one rail break; the two side tracks stay intact. */
    public static final int RAIL_BREAK_LENGTH = 2;

    /** Spacing of the sea-lantern lights along the tunnel (at z = 0, under the ceiling). */
    public static final int LAMP_SPACING = 16;

    /** Spacing of the switch stations ("支点") along X; one station is centred on every multiple. */
    public static final int STATION_SPACING = 512;

    /** Half length of a station along X: a 17-block-long room ({@code x = -8..8} around its centre). */
    public static final int STATION_HALF_LENGTH = 8;

    /** Half width of a station cross-section, in blocks ({@code z = -10..10}). */
    public static final int STATION_HALF_WIDTH = 10;

    /** Ceiling Y of a station (2 blocks higher than the normal tunnel). */
    public static final int STATION_CEILING_Y = 72;

    /** Number of bedrock layers at the world bottom (arrival safety floor). */
    public static final int BEDROCK_FLOOR_LAYERS = 1;

    /** Upper bound of blocks one chunk may write (tested; keeps the sample generation cheap). */
    public static final int MAX_WRITES_PER_CHUNK = 1400;

    /** What the cross-section wants at a block position (the writer maps it to an actual block). */
    public enum Part {
        /** Outside the tunnel: leave air. */
        NONE,
        /** Tunnel interior: leave air (explicit, for tests/analysis). */
        AIR,
        COBBLESTONE,
        STONE_BRICKS,
        RAIL,
        SEA_LANTERN,
        GLOWSTONE
    }

    private RailCorridor() {}

    /** True when {@code z} is one of the three track offsets. */
    public static boolean isRailZ(int z) {
        return z == RAIL_Z[0] || z == RAIL_Z[1] || z == RAIL_Z[2];
    }

    /** The station centre covering {@code x}, or {@code Integer.MIN_VALUE} when there is none. */
    public static int stationCenter(int x) {
        int remainder = Math.floorMod(x, STATION_SPACING);
        if (remainder <= STATION_HALF_LENGTH) {
            return x - remainder;
        }
        if (remainder >= STATION_SPACING - STATION_HALF_LENGTH) {
            return x - remainder + STATION_SPACING;
        }
        return Integer.MIN_VALUE;
    }

    /** True when the column is inside a station room. */
    public static boolean isStationX(int x) {
        return stationCenter(x) != Integer.MIN_VALUE;
    }

    /**
     * True for the deterministic rail break of {@code x}: the central track is absent so the player
     * has to cross a small gap. Repeated every {@link #RAIL_BREAK_SPACING} blocks, never inside a
     * station (the station is the "safe point" of the corridor).
     */
    public static boolean isRailBreak(int x) {
        return !isStationX(x) && Math.floorMod(x, RAIL_BREAK_SPACING) < RAIL_BREAK_LENGTH;
    }

    /** True when a normal cross-section has a sea lantern in its ceiling at {@code x}. */
    public static boolean isLampAt(int x) {
        return !isStationX(x) && Math.floorMod(x, LAMP_SPACING) == 0;
    }

    /** Half width of the cross-section at {@code x} (normal or station). */
    public static int halfWidthAt(int x) {
        return isStationX(x) ? STATION_HALF_WIDTH : HALF_WIDTH;
    }

    /** Ceiling Y of the cross-section at {@code x} (normal or station). */
    public static int ceilingYAt(int x) {
        return isStationX(x) ? STATION_CEILING_Y : CEILING_Y;
    }

    /**
     * The cross-section part at one block position.
     *
     * <p>Pure and deterministic: it depends only on the world coordinates, never on chunk order or a
     * random source, which is what makes the corridor infinite and stable across sessions.
     */
    public static Part partAt(int x, int y, int z) {
        boolean station = isStationX(x);
        int halfWidth = station ? STATION_HALF_WIDTH : HALF_WIDTH;
        int ceiling = station ? STATION_CEILING_Y : CEILING_Y;
        if (Math.abs(z) > halfWidth || y < FLOOR_Y || y > ceiling) {
            return Part.NONE;
        }
        int absZ = Math.abs(z);
        if (y == FLOOR_Y) {
            return station ? Part.STONE_BRICKS : Part.COBBLESTONE;
        }
        if (y == ceiling) {
            return Part.COBBLESTONE;
        }
        if (absZ == halfWidth) {
            return Part.COBBLESTONE;
        }
        // Interior of the corridor.
        if (y == RAIL_Y && isRailZ(z)) {
            if (z == 0 && isRailBreak(x)) {
                return Part.AIR;
            }
            return Part.RAIL;
        }
        if (y == ceiling - 1) {
            if (z == 0 && isLampAt(x)) {
                return Part.SEA_LANTERN;
            }
            if (station && isStationLamp(x, z, ceiling)) {
                return Part.GLOWSTONE;
            }
        }
        return Part.AIR;
    }

    /** Four glowstone lamps near the station's corners, under its higher ceiling. */
    static boolean isStationLamp(int x, int z, int ceiling) {
        int center = stationCenter(x);
        if (center == Integer.MIN_VALUE) {
            return false;
        }
        int dx = Math.abs(x - center);
        return dx == STATION_HALF_LENGTH - 2 && Math.abs(z) == STATION_HALF_WIDTH - 3;
    }

    /** The first solid Y of one column (tunnel ceiling), or the bedrock floor Y outside the tunnel. */
    public static int topSolidY(int x, int z, int minY) {
        if (Math.abs(z) <= halfWidthAt(x)) {
            return ceilingYAt(x);
        }
        return minY + BEDROCK_FLOOR_LAYERS - 1;
    }

    /** The cross-section width in blocks (2 * halfWidth + 1); exposed for documentation/tests. */
    public static int widthAt(int x) {
        return 2 * halfWidthAt(x) + 1;
    }
}
