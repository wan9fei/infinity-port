package net.jhjack.infinity.worldgen.structure;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.infinity.worldgen.random.Seeds;

/**
 * Pure arithmetic of the M40 "packed void" sample dimension (owner: packed-dev).
 *
 * <h2>What a packed dimension is</h2>
 *
 * <p>The terrain is air (the existing void router), and the dimension's <b>only</b> structure is one
 * type drawn from {@code packed.structurePool}. It is repeated vertically: {@code copies} pieces of
 * the structure are stacked from {@code minY + heightMargin} up to {@code maxY - heightMargin}, each
 * copy offset by {@link #stride(int, int)} so consecutive copies <b>overlap</b> by
 * {@code packed.overlap} blocks ("重叠交错"). Horizontally a high-density
 * {@code RandomSpreadStructurePlacement} lattice decides which chunk roots a column.
 *
 * <h2>Why a separate, Minecraft-free class</h2>
 *
 * <p>Every decision here (copies from span/usable, piece budget, stride, copy bottoms, pool parse,
 * placement invariant repair, the fail-closed dimension gate) is a pure function of numbers and
 * strings, so the whole mechanism is unit-testable on a bare JVM ({@code PackedMathTest}) without a
 * game bootstrap. The classes that do touch Minecraft ({@code PackedStructure},
 * {@code PackedStructures}, {@code PackedTuning}) call into this class for the math only.
 *
 * <h2>Default = zero behaviour change</h2>
 *
 * <p>Nothing in this class is on a default-config path: a plan is packed only when
 * {@code plan.packed.oneIn > 0} (legacy mode) or {@code plan.weight.packed > 0} (weighted mode), and
 * both default to {@code 0}. The defaults of the {@code packed.*} keys describe what a packed
 * dimension <i>would</i> look like once the gameplay module turns the kind on.
 */
public final class PackedMath {

    /**
     * "This id is not a packed dimension" / "this generator serves no packed dimension".
     *
     * <p>Same value as {@code DimensionManager.NO_ID} on purpose: both are "no id" markers, and a
     * real dimension id is never {@link Integer#MIN_VALUE} (the id is a positive/negative decimal in
     * {@code infinity:dim_<id>}).
     */
    public static final int NO_DIMENSION = Integer.MIN_VALUE;

    /** Salt of the structure choice (ASCII {@code "PACKSTR"}); deterministic per dimension id. */
    public static final long STRUCTURE_SALT = 0x5041_434B_5354_524CL;

    /** Legacy M40 default {@code packed.structurePool}, upgraded automatically by infinity-gameplay. */
    public static final String LEGACY_DEFAULT_POOL = "trial_chambers,mineshaft,stronghold";

    /** The default {@code packed.structurePool}: nine benchmark-verified structures. */
    public static final String DEFAULT_POOL =
            "trial_chambers,mineshaft,stronghold,fortress,bastion_remnant,ancient_city,end_city,"
                    + "mansion,monument";

    /**
     * Default total piece budget of one packed start ({@code packed.maxPieces}).
     *
     * <p>Measured in the M40 local smoke run (see {@code docs/research/101-m40-packed-void-impl.md}):
     * a {@code trial_chambers} copy is ~230 pieces (not the ~100 the design report estimated), and
     * filling the 384-block box with an 8-block overlap needs 8-12 copies, i.e. up to ~2800 pieces.
     * 3072 is the smallest round budget that still lets the user-named showcase structure reach
     * {@code maxY-10} on every seed measured, while the hard budget itself (the NBT protection) is
     * implemented independently of this number.
     */
    public static final int DEFAULT_MAX_PIECES = 3072;

    /** Upper hard cap of {@code copies} (16 configured * a few extra for explicit overrides). */
    public static final int MAX_COPIES_HARD_CAP = 32;

    private PackedMath() {}

    // ---------------------------------------------------------------------------------------
    // Structure selection
    // ---------------------------------------------------------------------------------------

    /** The deterministic pool index of one dimension id ({@code 0..size-1}); {@code -1} for an empty pool. */
    public static int structureIndex(int dimensionId, int poolSize) {
        if (poolSize <= 0) {
            return -1;
        }
        return (int) Math.floorMod(Seeds.mix64((long) dimensionId ^ STRUCTURE_SALT), (long) poolSize);
    }

    /**
     * The one structure type of a packed dimension: a pure function of the dimension id and the pool.
     *
     * <p>Only used for an <b>unvisited</b> id: a visited id keeps the {@code packedStructureId} of its
     * persisted plan, so changing the pool never re-shapes an already generated dimension. Pool order
     * is therefore sensitive on purpose ({@code PackedTuning} documents it).
     *
     * @param pool the parsed {@code packed.structurePool} (null/empty = nothing selected)
     * @return the structure id, or {@code ""} when the pool is empty
     */
    public static String structureFor(int dimensionId, List<String> pool) {
        if (pool == null || pool.isEmpty()) {
            return "";
        }
        return pool.get(structureIndex(dimensionId, pool.size()));
    }

    /**
     * Parses the comma separated {@code packed.structurePool}, trimming and dropping blank entries.
     *
     * <p>Ids are kept verbatim otherwise (a full id such as {@code infinity:ship} and a bare vanilla
     * id such as {@code trial_chambers} are both legal); registration resolves the actual key.
     */
    public static List<String> parsePool(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (String element : text.split(",")) {
            String trimmed = element.strip();
            if (!trimmed.isEmpty()) {
                ids.add(trimmed);
            }
        }
        return List.copyOf(ids);
    }

    // ---------------------------------------------------------------------------------------
    // Vertical stacking
    // ---------------------------------------------------------------------------------------

    /**
     * The y distance between two consecutive copies: {@code span - overlap}, but at least 1.
     *
     * <p>{@code overlap >= span} collapses the stride to 1 (the copies then tile almost every layer,
     * which is a legal but expensive configuration; the copy budget in
     * {@link #resolveCopies(int, int, int, int, int)} keeps it bounded).
     */
    public static int stride(int span, int overlap) {
        if (span <= 0) {
            return 1;
        }
        return Math.max(1, span - Math.max(0, overlap));
    }

    /**
     * The stride actually used for a <b>final</b> copy count, so the stack reaches the window top.
     *
     * <p>The design intent is a fixed {@link #stride(int, int)} ({@code span - overlap}), i.e.
     * consecutive copies <b>overlap</b> ("重叠交错"). That is only possible when the piece budget can
     * afford the copies the overlap implies. When it cannot (a 300-piece trial-chambers copy over a
     * 384-block box, a small stronghold copy that would need 40+ copies to overlap), a fixed
     * {@code span-overlap} stride would leave the middle of the column empty — which is exactly the
     * acceptance failure measured in the M40 smoke run (stronghold covered {@code maxY-10} on only
     * 50% of its starts). The fallback therefore <b>stretches</b> the stack evenly instead: the
     * copies may then have small gaps, but the column is covered from {@code minY+margin} to
     * {@code maxY-margin} on every seed. The base stride wins whenever it already covers (i.e. the
     * normal, intended overlap look).
     *
     * @param span   vertical span of one copy
     * @param usable {@code (maxY - margin) - (minY + margin)}
     * @param overlap {@code packed.overlap}
     * @param copies the final copy count ({@code >= 1})
     */
    public static int coverageStride(int span, int usable, int overlap, int copies) {
        if (copies <= 1 || span <= 0 || usable <= 0) {
            return stride(span, overlap);
        }
        int base = stride(span, overlap);
        int fill = (int) Math.ceil((usable - span) / (double) (copies - 1));
        return Math.max(base, Math.max(1, fill));
    }

    /**
     * How many copies actually fit into the usable height window ({@code usable = top - bottom}).
     *
     * @param span       vertical span of one copy ({@code base bbox getYSpan})
     * @param usable     {@code (maxY - margin) - (minY + margin)}
     * @param overlap    {@code packed.overlap}
     * @param configured {@code packed.copies}; {@code <= 0} = automatic
     * @param maxCopies  {@code packed.maxCopies}, the hard cap of auto and explicit values
     * @return the copy count; always {@code >= 1}
     */
    public static int resolveCopies(int span, int usable, int overlap, int configured, int maxCopies) {
        int cap = Math.max(1, Math.min(maxCopies, MAX_COPIES_HARD_CAP));
        if (span <= 0) {
            return 1;
        }
        if (configured > 0) {
            return Math.max(1, Math.min(configured, cap));
        }
        if (usable <= span) {
            return 1;
        }
        int stride = stride(span, overlap);
        int effectiveOverlap = Math.min(Math.max(0, overlap), span - 1);
        int needed = (int) Math.ceil((usable - effectiveOverlap) / (double) stride);
        return Math.max(1, Math.min(needed, cap));
    }

    /**
     * The real {@code packed.maxPieces} budget: never let {@code copies * piecesPerCopy} exceed it.
     *
     * <p>This is the only defence against a piece-count explosion in the chunk NBT (a save can be
     * written with megabytes per candidate chunk otherwise). A single copy that is already above the
     * budget is still kept: a packed dimension with one copy is a valid (if short) result.
     *
     * @param copies        requested copies (0 = "do not generate")
     * @param piecesPerCopy pieces of copy 0 (the estimate for every copy)
     * @param maxPieces     the configured total budget
     * @return the allowed copy count ({@code 0..copies}); 0 when {@code copies <= 0}
     */
    public static int applyPieceBudget(int copies, int piecesPerCopy, int maxPieces) {
        if (copies <= 0) {
            return 0;
        }
        int perCopy = Math.max(1, piecesPerCopy);
        int budget = Math.max(1, maxPieces);
        int allowed = budget / perCopy;
        if (allowed < 1) {
            allowed = 1;
        }
        return Math.min(copies, allowed);
    }

    /** The bottom y of copy {@code index} (copy 0 starts at the window bottom). */
    public static int copyBottom(int bottom, int stride, int index) {
        if (index <= 0) {
            return bottom;
        }
        return bottom + stride * index;
    }

    /** The top y of copy {@code index}: {@code bottom + span - 1}. */
    public static int copyTop(int bottom, int stride, int span, int index) {
        int effectiveSpan = Math.max(1, span);
        return copyBottom(bottom, stride, index) + effectiveSpan - 1;
    }

    // ---------------------------------------------------------------------------------------
    // Placement invariant
    // ---------------------------------------------------------------------------------------

    /**
     * Repairs the {@code RandomSpreadStructurePlacement} invariant {@code separation < spacing}.
     *
     * <p>26.3 only validates it in the codec, so a hand-built placement (which is what the packed
     * structure set is) has to clamp the separation itself: {@code separation} outside
     * {@code 0..spacing-1} becomes the nearest legal value, and a non-positive spacing becomes 1.
     */
    public static int clampSeparation(int spacing, int separation) {
        int effectiveSpacing = Math.max(1, spacing);
        if (separation < 0) {
            return 0;
        }
        return Math.min(separation, effectiveSpacing - 1);
    }

    // ---------------------------------------------------------------------------------------
    // Fail-closed dimension gate
    // ---------------------------------------------------------------------------------------

    /**
     * The M40 fail-closed gate: true only when the generator <b>is serving</b> the structure's own
     * dimension id.
     *
     * <p>A {@link #NO_DIMENSION} on either side means "this structure/generator is not packed", so
     * the answer is always false. The engine class (not this method) is what does the
     * {@code instanceof RandomNoiseChunkGenerator} part, which keeps this class free of Minecraft.
     */
    public static boolean isPackedTarget(int generatorDimensionId, int structureDimensionId) {
        if (generatorDimensionId == NO_DIMENSION || structureDimensionId == NO_DIMENSION) {
            return false;
        }
        return generatorDimensionId == structureDimensionId;
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /**
     * The one-line diagnostics of the configured packed knobs (the {@code [packed]} registration log
     * and {@code /infinity perf}); values are passed in so this class stays config-free.
     */
    public static String describe(boolean enabled, String pool, int spacing, int separation,
                                  int copies, int maxCopies, int overlap, int heightMargin,
                                  int maxPieces, int salt, int maxDimensions) {
        return "enabled=" + enabled
                + " pool=[" + (pool == null ? "" : pool) + "]"
                + " spacing=" + spacing + "/" + separation
                + " copies=" + (copies <= 0 ? "auto" : Integer.toString(Math.min(copies, maxCopies)))
                + "<=" + maxCopies
                + " overlap=" + overlap
                + " margin=" + heightMargin
                + " maxPieces=" + maxPieces
                + " salt=" + salt
                + " maxDimensions=" + maxDimensions;
    }
}
