package net.jhjack.infinity.worldgen;

/**
 * Pure arithmetic of the arrival <b>target height</b> of a random dimension.
 *
 * <h2>Why the arrival height is randomised per dimension id</h2>
 *
 * <p>20w14 builds the arrival portal with {@code PortalForcer#createPortal}, which searches the
 * ±16 column spiral from {@code MOTION_BLOCKING} downwards. On a nether-like ({@code CAVES}) random
 * dimension that means the frame lands on the <b>first floor under the roof</b> — measured at
 * y=230 of a roof at 252, and y=126 of a roof at 188 — so the player always arrives at the very top
 * of the cave band and has to dig down to reach the dimension. The same "always the same relative
 * height" happens on the other presets.
 *
 * <p>The fix is to draw a <b>target y</b> per dimension id from a band that depends on the preset
 * (cave band below the roof, full height for floating/noodle/void, the surface for a surface
 * dimension) and then let the portal search pick the ground spot <i>nearest that target</i>
 * ({@code ArrivalPortal.searchGround}). The draw is a pure function of the id, so a dimension always
 * arrives at the same height.
 *
 * <p>No Minecraft dependency on purpose: the band rules and the distribution are unit-testable on a
 * bare JVM (see {@code ArrivalHeightTest}).
 */
public final class ArrivalHeight {

    /** The terrain preset an arrival band is derived from. */
    public enum Kind {
        /** A surface dimension: the band hugs the terrain surface. */
        SURFACE,
        /** A nether-like dimension with a roof: the band is the cave volume below the roof. */
        CAVES,
        /** A floating-island dimension: islands can be anywhere, so the whole build height. */
        FLOATING,
        /** The M28 noodle preset: hollow stone ribbons anywhere, so the whole build height. */
        NOODLE,
        /**
         * The M37 line/plane preset: straight lines and planes spanning the whole build height, so
         * any y is a valid arrival height (the same band as {@link #FLOATING}/{@link #NOODLE}).
         *
         * <p>M39 note: the defaults no longer generate the infinite horizontal floor family, so a
         * line/plane dimension has <b>no guaranteed horizontal landing surface</b>. The geometry
         * feature compensates with a deterministic 3x3 pad in chunk (0,0) at
         * {@link #linePlanePadY(int, int, int)}; the {@code SpawnFinder} 3x3 platform is still the
         * last-resort fallback, so the changed default cannot leave a player in the void.
         */
        LINE_PLANE,
        /** A void preset: no terrain, but the random shapes/features sit anywhere. */
        VOID
    }

    /** An inclusive band of candidate target heights. */
    public record Band(int low, int high) {

        /** Number of y values in the band (at least 1). */
        public int span() {
            return this.high - this.low + 1;
        }
    }

    /**
     * SplitMix64 salt of the arrival height.
     *
     * <p>Deliberately its own constant: reusing the lush/void/noodle salts would correlate the
     * arrival height with preset choices (a dimension that is void for one salt would also be
     * "top of the band" for the other).
     */
    public static final long SALT = 0x41525259_564C4854L; // "ARRYVLHT"

    /** Below this many blocks over the lava sea the arrival would be a lava bath. */
    public static final int LAVA_CLEARANCE = 8;

    /** Keep the arrival band this far below a roof. */
    public static final int ROOF_CLEARANCE = 10;

    /** Distance from the world bottom/top for the "anywhere" presets. */
    public static final int EDGE_MARGIN = 24;

    /** Below the terrain surface the arrival target may go (surface preset). */
    public static final int SURFACE_BELOW = 6;

    /** Above the terrain surface the arrival target may go (surface preset). */
    public static final int SURFACE_ABOVE = 10;

    /** Bottom margin of the cave band ({@code minY + this}). */
    public static final int CAVES_BOTTOM_MARGIN = 16;

    private ArrivalHeight() {}

    /**
     * The target-height band of one dimension.
     *
     * @param kind    terrain preset of the dimension
     * @param minY    the dimension's bottom
     * @param maxY    the dimension's top
     * @param roofCap the highest y a ceiling dimension may use ({@code SpawnFinder.roofStart})
     * @param lavaTop the top of a caves dimension's lava sea ({@code SpawnSearchMath.LAVA_SEA_TOP})
     * @param surface the noise surface of column (0,0), or the sea level when unknown
     */
    public static Band band(Kind kind, int minY, int maxY, int roofCap, int lavaTop, int surface) {
        int floor = minY + 2;
        int ceil = maxY - 2;
        int low;
        int high;
        switch (kind) {
            case CAVES -> {
                // Never the roof (that is where 20w14's MOTION_BLOCKING search landed) and never the
                // lava sea: the band is the cave volume in between.
                low = Math.max(minY + CAVES_BOTTOM_MARGIN, lavaTop + LAVA_CLEARANCE);
                high = roofCap - ROOF_CLEARANCE;
            }
            case FLOATING, NOODLE, LINE_PLANE, VOID -> {
                // Islands / ribbons / lines+planes / shapes can be anywhere in the box.
                low = minY + EDGE_MARGIN;
                high = maxY - EDGE_MARGIN;
            }
            case SURFACE -> {
                // Stay on the terrain: the band only jitters the relative height a little.
                low = surface - SURFACE_BELOW;
                high = surface + SURFACE_ABOVE;
            }
            default -> {
                low = minY + EDGE_MARGIN;
                high = maxY - EDGE_MARGIN;
            }
        }
        low = Math.max(floor, low);
        high = Math.min(ceil, high);
        if (high < low) {
            // A degenerate band (a 16-block-high dimension, a roof under the lava sea): keep one
            // usable value instead of an inverted range.
            high = low;
        }
        return new Band(low, high);
    }

    /**
     * The target y of one dimension: a deterministic, well-spread draw from {@code band}.
     *
     * <p>Same id ⇒ same y (a dimension always arrives at the same height, which is what makes
     * {@code spawnById} and the portal reuse consistent). Different ids are spread over the whole
     * band instead of clustering at one end.
     */
    public static int targetY(int dimensionId, Band band) {
        long mixed = mix64((long) dimensionId * 0x9E3779B97F4A7C15L + SALT);
        int span = band.span();
        int offset = (int) Math.floorMod(mixed, (long) span);
        return band.low() + offset;
    }

    /**
     * The y of the deterministic 3x3 arrival pad of a line/plane dimension (M39).
     *
     * <p>M39 removed the infinite horizontal floor family from the line/plane kind, so the geometry
     * no longer guarantees a horizontal landing surface in every chunk. The line/plane feature
     * writes a 3x3 pad of the dimension's own material in chunk {@code (0,0)} at this y, which is
     * exactly the height the arrival search aims at ({@link #Kind#LINE_PLANE}'s band), so a player
     * (or a portal frame search) near the spawn column always has a safe, deterministic landing
     * place even before any tilted plane is reachable.
     *
     * <p>Pure function of the dimension id and the build box: the same dimension always has its pad
     * at the same place, and the feature only writes it into its own chunk.
     *
     * @param dimensionId the dimension id ({@code DimensionSpec#id()})
     * @param minY        the dimension's bottom ({@code level.getMinY()})
     * @param maxY        the dimension's top ({@code level.getMaxY()})
     */
    public static int linePlanePadY(int dimensionId, int minY, int maxY) {
        // The roof cap / lava top / surface arguments are ignored by the LINE_PLANE branch of band().
        Band band = band(Kind.LINE_PLANE, minY, maxY, maxY - 2, minY, minY);
        return targetY(dimensionId, band);
    }

    /** SplitMix64 finaliser; the same mixer the other per-id coins of this port use. */
    private static long mix64(long value) {
        long z = value;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
