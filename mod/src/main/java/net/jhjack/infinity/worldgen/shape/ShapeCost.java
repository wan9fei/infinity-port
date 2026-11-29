package net.jhjack.infinity.worldgen.shape;

/**
 * The cost model of one {@link ShapeFeature} placement, and the arithmetic of the two caps that keep
 * it bounded.
 *
 * <h2>Why a shape is expensive in 26.3</h2>
 * The original 1.16 body writes {@code (2r+1)³} candidate positions, filtered by the metric, with one
 * {@code setBlock(..., 3)} per surviving block. In 1.16 that was a chunk-array write; in 26.3 the same
 * call also updates the light engine, the block-update queue and the neighbour shape updates, on a
 * <b>worldgen worker thread</b>, and costs one to two orders of magnitude more. The area grows with the
 * cube of the radius, so the numbers explode fast:
 *
 * <pre>
 * metric      r=5    r=8     r=10    r=12     r=15
 * euclidian     485   2103    4139    7123    13997
 * taxicab       129    575    1159    2047     4089
 * chessboard    729   3375    6859   12167    24389
 * </pre>
 *
 * <p>Multiply by the decorator count and the "seconds per chunk" the user reported appears: a
 * {@code chessboard} shape of radius 15 placed 49 times by {@code dungeons} is
 * {@code 24389 × 49 = 1,195,061} block writes for <b>one</b> chunk, and 26.3 asks for that chunk in
 * the middle of a tick. The performance fix therefore has two independent caps:
 *
 * <ol>
 *   <li>{@link #clampCount(int, int)} — the {@code shapeMaxCount} cap applied to the decorator's
 *       {@code CountPlacement} (the 49× multiplier),</li>
 *   <li>{@link #clip(int, int)} — the {@code shapeMaxBlocks} cap applied per placement (the r³
 *       multiplier).</li>
 * </ol>
 *
 * <p>Everything here is plain Java on purpose: the estimates are computed on every level build and
 * are unit-tested in {@code ShapeCostTest} without a running game.
 */
public final class ShapeCost {

    /** {@code shapeMaxBlocks} default: at most this many block writes per placement. */
    public static final int DEFAULT_MAX_BLOCKS = 4096;

    /** {@code shapeMaxCount} default: at most this many placements per chunk for a shape feature. */
    public static final int DEFAULT_MAX_COUNT = 6;

    /** {@code slowChunkLogMs} default: a chunk decoration slower than this is logged at WARN. */
    public static final int DEFAULT_SLOW_CHUNK_MS = 250;

    /**
     * A cap of zero (or less) disables the corresponding cap; the shape then behaves like 20w14.
     *
     * <p>Deliberately a named constant: {@code -Dinfinity.shapeMaxBlocks=0} and
     * {@code -Dinfinity.shapeMaxCount=0} are the documented "give me the original cost" escape hatch.
     */
    public static final int NO_CAP = 0;

    /**
     * Radii up to this value are counted <b>exactly</b> (the loop is at most 51³ = 132,651 integer
     * points); anything larger uses the continuous volume, which is accurate enough for a log line and
     * cannot be made to spin by a hand-crafted {@code ShapeFeature} with a silly radius.
     */
    private static final int EXACT_RADIUS_LIMIT = 25;

    private ShapeCost() {}

    /** Whether {@code cap} is an active cap (any positive value). */
    public static boolean capped(int cap) {
        return cap > NO_CAP;
    }

    /**
     * How many integer offsets of radius {@code radius} the metric keeps.
     *
     * <p>This is exactly the number of candidates {@link ShapeFeature#place} writes (the metric test is
     * the same {@code distance < radius}), so it is the truthful per-placement block count, not an
     * approximation, for the 1..15 range the {@link ShapeRadii} lottery produces.
     */
    public static int blocksAt(ShapeMetric metric, double radius) {
        if (metric == null || !(radius > 0.0) || Double.isNaN(radius)) {
            return 0;
        }
        int extent = (int) Math.ceil(radius);
        if (extent <= EXACT_RADIUS_LIMIT) {
            int count = 0;
            for (int dz = -extent; dz <= extent; dz++) {
                for (int dy = -extent; dy <= extent; dy++) {
                    for (int dx = -extent; dx <= extent; dx++) {
                        if (metric.distance(dx, dy, dz) < radius) {
                            count++;
                        }
                    }
                }
            }
            return count;
        }
        // Continuous volume of the same solid: 4/3πr³ (sphere), 4/3r³ (L1 ball), 8r³ (L∞ ball).
        double volume = switch (metric) {
            case EUCLIDIAN -> 4.0 / 3.0 * Math.PI * radius * radius * radius;
            case TAXICAB -> 4.0 * radius * radius * radius / 3.0;
            case CHESSBOARD -> 8.0 * radius * radius * radius;
        };
        return (int) Math.min(Integer.MAX_VALUE, Math.round(volume));
    }

    /** The worst-case block count of one {@link ShapeFeature} (its largest radius). */
    public static int worstCaseBlocks(ShapeFeature shape) {
        return shape == null ? 0 : blocksAt(shape.metric(), shape.radiusMax());
    }

    /**
     * {@code count} limited to {@code cap}; a non-positive {@code cap} disables the cap.
     *
     * <p>Negative counts are clamped to zero because {@code IntProvider#sample} is not allowed to
     * produce one and a decorator with a negative count would otherwise "un-place" positions.
     */
    public static int clampCount(int count, int cap) {
        int positive = Math.max(0, count);
        return capped(cap) ? Math.min(cap, positive) : positive;
    }

    /**
     * The number of block writes still allowed after {@code alreadyWritten} writes.
     *
     * <p>{@code Integer.MAX_VALUE} means "unlimited" (no cap configured), which is what
     * {@link ShapeFeature} uses for the pre-existing 7-argument entry point.
     */
    public static int remaining(int alreadyWritten, int cap) {
        if (!capped(cap)) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, cap - Math.max(0, alreadyWritten));
    }

    /** Whether a placement that already wrote {@code written} blocks has hit the cap. */
    public static boolean clip(int written, int cap) {
        return capped(cap) && written >= cap;
    }
}
