package net.jhjack.infinity.server;

import java.util.Locale;

/**
 * The pure shape test of the falling-block burst detector (M39).
 *
 * <h2>What is measured</h2>
 *
 * <p>The detector is fed one sample per level tick: {@code n(t)} = how many
 * {@code FallingBlockEntity} instances the level ticked in that tick (counted by
 * {@code EntityTickCountMixin} at {@code ServerLevel#tickNonPassenger} HEAD). That is a direct measure
 * of the falling-block cost, not a guess from the entity list: an entity that does not tick costs
 * nothing (the idle-dimension freeze skips exactly those), and the 2026-11-23/24 logs show the
 * server's cost following the ticking-entity counts.
 *
 * <h2>Dual criteria (both implemented, either one fires the kill)</h2>
 *
 * <h3>(a) The cubic criterion — the user's original wording</h3>
 *
 * <p>Three-dimensional collapse growth can be roughly cubic in time. All of these must hold:
 *
 * <ol>
 *   <li>at least {@link #MIN_SAMPLES} samples exist (three increments),</li>
 *   <li>the last three samples strictly increase: {@code n[m-3] < n[m-2] < n[m-1]},</li>
 *   <li>the increments strictly increase (second difference
 *       {@code (n[m-1]-n[m-2]) - (n[m-2]-n[m-3]) > 0}): this rejects constants, linear ramps,
 *       sawtooth noise and any decelerating flood,</li>
 *   <li>extend the strictly-convex suffix backwards as far as it goes; {@code t0} is the last sample
 *       before that suffix (the "count started monotonically rising" point) and
 *       {@code elapsed = m - 1 - t0},</li>
 *   <li>cubic gate: {@code n >= cubicFactor * elapsed^3} (inclusive).</li>
 * </ol>
 *
 * <h3>(b) The fast-onset criterion — added after the 2026-11-24 evidence</h3>
 *
 * <p>{@code docs/recon/87-playtest-evidence.md} §5 proves that the three real sand-collapse series of
 * the second play-test are <b>not</b> cubic: they are "one huge first wave (0 → ~10,000 falling
 * entities inside 20-22 s) → bounded plateau → periodic cleanup sawtooth → decaying refill rate"
 * ({@code dim_1516343260}: 9,847 at the first cleanup; {@code dim_2122953629}: 4,543 → 5,158 → … →
 * 1,165 over 154 s; {@code dim_1816623690}: 6,122 → … → 1,894, monotonically draining). No monotone
 * acceleration, no {@code t^3} necessary condition — a cubic-only detector would <b>miss the real
 * storm</b> and would only start to react after the plateau, which is exactly the "watchdog reacts too
 * slowly" complaint.
 *
 * <p>So the second criterion looks at the first wave itself: {@code n >= minEntities} and the net
 * growth over the last {@code fastWindowTicks} ticks is at least
 * {@code guard.fallingBurstGrowthPerWindow}:
 *
 * <pre>
 *   growth = n[last] - n[last - fastWindowTicks]   (the oldest available sample when the window
 *                                                   is not full yet)
 *   burst  = n >= minEntities AND growth >= growthPerWindow
 * </pre>
 *
 * <p>With the defaults (200 entities / 200 net growth / 20 ticks) a first wave of 10,000 entities is
 * caught inside the first second, i.e. long before the per-tick spawn cap
 * {@code fallingBlockMaxPerTick=256} has been saturated for a while (the evidence report §5.3 shows
 * that this cap is the only thing that stood between the server and the storm). A plateau
 * ({@code growth <= 0}), a cleanup sawtooth and a draining series all fail the fact that the net
 * growth is measured against a sample from one second ago; a genuine refill (the evidence's
 * "cleanup did not stop the supply source") does fire again, which is correct until the post-kill hold
 * freeze stops the supply.
 *
 * <p>Config: {@code guard.fallingBurstFastOnset} (default true) and
 * {@code guard.fallingBurstGrowthPerWindow} (default 200) control (b);
 * {@code guard.fallingBurstCubicFactor} (default 0.001) controls (a). Both criteria share the
 * {@code guard.fallingBurstMinEntities} absolute gate: a positive minimum is mandatory, otherwise the
 * detector is off ({@code <= 0} = "off", consistent with the rest of the guard configuration).
 *
 * <h2>Worked vectors (see {@code FallBurstMathTest})</h2>
 *
 * <pre>
 *   perfect cubic      n = 0, 1, 8, 27, 64, 125, 216, 343, 512   -> burst (cubic)
 *   first wave onset   n = 0,0,0,0,120,480,1200,2600,4800,9847   -> burst (fast onset, +9847/s)
 *   real plateau       n = 9000, 9200, 9100, 9300, 9200, 9100    -> no burst (growth 100 < 200)
 *   real draining      n = 6122, 4402, 4200, 4351, 3356, 2781 …  -> no burst
 *   linear / constant / sawtooth                                 -> no burst
 *   just below min     n = 0,1,8,...,7^3 with minEntities=400    -> no burst
 * </pre>
 */
public final class FallBurstMath {

    /** The minimum sample count the cubic criterion needs: three increments (four samples). */
    public static final int MIN_SAMPLES = 4;

    /** The minimum sample count the fast-onset criterion needs: one growth measurement. */
    public static final int MIN_FAST_SAMPLES = 2;

    private FallBurstMath() {}

    /** Which criterion fired. */
    public enum Criterion {
        /** No criteria were enabled (or nothing fired). */
        NONE,
        /** The user's cubic-growth criterion (a). */
        CUBIC,
        /** The measured first-wave onset criterion (b). */
        FAST_ONSET
    }

    /** Why {@link #detect(int[], Criteria)} did or did not report a burst. */
    public enum Reason {
        /** Both criteria are switched off ({@code fallingBurstKill=false} or both gates {@code <= 0}). */
        DISABLED,
        /** Not enough samples for any enabled criterion yet. */
        NOT_ENOUGH_SAMPLES,
        /** The shared absolute count gate was not reached. */
        BELOW_MIN_ENTITIES,
        /** The cubic criterion's last three samples are not strictly convex. */
        NOT_ACCELERATING,
        /** The fast-onset criterion's net growth over its window is too small. */
        BELOW_GROWTH,
        /** The cubic shape was convex but the count did not reach the cubic gate. */
        BELOW_CUBIC,
        /** A criterion fired: kill the falling blocks now. */
        BURST
    }

    /**
     * The configuration of one detection run.
     *
     * @param minEntities      the shared absolute gate (positive)
     * @param cubicFactor      (a) coefficient; {@code <= 0} disables (a)
     * @param fastOnset        whether (b) is switched on
     * @param growthPerWindow  (b) net-growth threshold inside the window
     * @param fastWindowTicks  (b) the growth window, in level ticks
     */
    public record Criteria(int minEntities, double cubicFactor, boolean fastOnset,
                           int growthPerWindow, int fastWindowTicks) {}

    /**
     * One detection result.
     *
     * @param burst              whether the dimension is in a falling-block burst
     * @param reason             the first failed gate (or {@link Reason#BURST})
     * @param criterion          which criterion fired ({@link Criterion#NONE} when not a burst)
     * @param n                  the latest sample (falling-entity ticks of the last level tick)
     * @param elapsedTicks       (a) {@code t - t0} of the convex suffix, 0 when (a) did not apply
     * @param t0Index            (a) index inside the samples array of the "started rising" point
     * @param cubicThreshold     (a) {@code cubicFactor * elapsedTicks^3}; not finite when (a) did not apply
     * @param effectiveThreshold the largest count-type gate (minEntities / cubic); logging
     * @param secondDifference   (a) the latest second difference (diagnostics)
     * @param growth             (b) {@code n[last] - n[last - fastWindowTicks]} (diagnostics)
     * @param growthThreshold    (b) the configured {@code growthPerWindow}
     * @param growthWindowTicks  (b) the window actually used
     * @param samples            how many samples the shape test used
     * @param minEntities        the absolute gate used
     * @param cubicFactor        the cubic coefficient used
     */
    public record Detection(boolean burst, Reason reason, Criterion criterion, int n, int elapsedTicks,
                            int t0Index, double cubicThreshold, double effectiveThreshold,
                            int secondDifference, int growth, int growthThreshold, int growthWindowTicks,
                            int samples, int minEntities, double cubicFactor) {

        /** Whether the caller must kill the dimension's {@code FallingBlockEntity}s now. */
        public boolean triggersKill() {
            return this.burst;
        }

        /**
         * The stable, greppable log body:
         * {@code n=... elapsed=... cubic=... threshold=... growth=... growthWindow=... criterion=...}.
         */
        public String describe() {
            return "n=" + this.n + " elapsed=" + this.elapsedTicks
                    + " cubic=" + format(this.cubicThreshold)
                    + " threshold=" + format(this.effectiveThreshold)
                    + " growth=" + this.growth + "/" + this.growthThreshold
                    + " growthWindow=" + this.growthWindowTicks
                    + " second=" + this.secondDifference + " samples=" + this.samples
                    + " criterion=" + this.criterion.name().toLowerCase(Locale.ROOT)
                    + " (" + this.reason.name().toLowerCase(Locale.ROOT) + ")";
        }

        private static String format(double value) {
            return Double.isFinite(value) ? String.format(Locale.ROOT, "%.1f", value) : "n/a";
        }
    }

    /** An empty/no-burst result. */
    public static Detection none(Reason reason, Criterion criterion, int n, int minEntities,
                                 double cubicFactor, int growth, int growthThreshold,
                                 int growthWindowTicks) {
        return new Detection(false, reason, criterion, n, 0, -1, Double.POSITIVE_INFINITY,
                Math.max(minEntities > 0 ? minEntities : 0, 0), 0, growth, growthThreshold,
                growthWindowTicks, 0, minEntities, cubicFactor);
    }

    /** The cubic-only signature, kept for tests and for callers that predate the dual criteria. */
    public static Detection detect(int[] samples, int minEntities, double cubicFactor) {
        return detect(samples, new Criteria(minEntities, cubicFactor, false, 0, 0));
    }

    /**
     * The dual-criteria decision of one dimension's falling-entity sample series.
     *
     * <p>The array is expected to be the <b>rolling window</b> ending at the current level tick,
     * oldest first (the tracker keeps the last {@code guard.fallingBurstWindowTicks} samples). Only the
     * tail of the array is inspected, so a full window that starts in the middle of an older burst is
     * still handled: the convex suffix simply starts earlier.
     */
    public static Detection detect(int[] samples, Criteria criteria) {
        Criteria config = criteria == null
                ? new Criteria(0, 0.0d, false, 0, 0) : criteria;
        int minEntities = config.minEntities();
        double cubicFactor = finiteNonNegative(config.cubicFactor());
        int growthThreshold = saneCount(config.growthPerWindow());
        int growthWindow = Math.max(1, config.fastWindowTicks());
        boolean cubicEnabled = cubicFactor > 0.0d;
        boolean fastEnabled = config.fastOnset() && growthThreshold > 0;
        if (!cubicEnabled && !fastEnabled) {
            return none(Reason.DISABLED, Criterion.NONE, lastSample(samples), minEntities,
                    cubicFactor, 0, growthThreshold, growthWindow);
        }
        if (samples == null || samples.length == 0 || minEntities <= 0) {
            // A positive absolute gate is mandatory for both criteria ("0 = off").
            return none(Reason.DISABLED, Criterion.NONE, lastSample(samples), minEntities,
                    cubicFactor, 0, growthThreshold, growthWindow);
        }
        if (samples.length < MIN_FAST_SAMPLES) {
            return none(Reason.NOT_ENOUGH_SAMPLES, Criterion.NONE, lastSample(samples),
                    minEntities, cubicFactor, 0, growthThreshold, growthWindow);
        }
        int m = samples.length;
        int n = clampSample(samples[m - 1]);
        // Shared absolute gate first: without it a 3-entity "burst" would be killed.
        if (n < minEntities) {
            return none(Reason.BELOW_MIN_ENTITIES, Criterion.NONE, n, minEntities, cubicFactor, 0,
                    growthThreshold, growthWindow);
        }

        // (b) fast onset: net growth inside the last `growthWindow` level ticks.
        int baselineIndex = Math.max(0, m - 1 - growthWindow);
        int growth = n - clampSample(samples[baselineIndex]);
        int usedWindow = m - 1 - baselineIndex;

        // (a) cubic analysis (also used for the diagnostics of a fast-onset hit).
        CubicShape cubic = cubicEnabled ? analyseCubic(samples, cubicFactor) : CubicShape.NA;
        if (fastEnabled && growth >= growthThreshold) {
            // Prefer the fast criterion in the reported `criterion` because it is the one that fires on
            // the actual measured first wave; the cubic fields stay in the record for diagnostics.
            return new Detection(true, Reason.BURST, Criterion.FAST_ONSET, n,
                    cubic.elapsedTicks, cubic.t0Index, cubic.cubicThreshold,
                    Math.max(minEntities, cubic.effectiveThreshold()), cubic.secondDifference, growth,
                    growthThreshold, usedWindow, m, minEntities, cubicFactor);
        }
        if (cubicEnabled && m >= MIN_SAMPLES && cubic.convex && n >= cubic.cubicThreshold) {
            return new Detection(true, Reason.BURST, Criterion.CUBIC, n, cubic.elapsedTicks,
                    cubic.t0Index, cubic.cubicThreshold,
                    Math.max(minEntities, cubic.cubicThreshold), cubic.secondDifference, growth,
                    growthThreshold, usedWindow, m, minEntities, cubicFactor);
        }
        Reason reason;
        if (cubicEnabled && cubic.convex && m >= MIN_SAMPLES && !(n >= cubic.cubicThreshold)) {
            reason = Reason.BELOW_CUBIC;
        } else if (cubicEnabled && m >= MIN_SAMPLES && !cubic.convex) {
            reason = Reason.NOT_ACCELERATING;
        } else if (fastEnabled && growth < growthThreshold) {
            reason = Reason.BELOW_GROWTH;
        } else if (cubicEnabled && m < MIN_SAMPLES) {
            reason = Reason.NOT_ENOUGH_SAMPLES;
        } else {
            reason = Reason.NOT_ACCELERATING;
        }
        return new Detection(false, reason, Criterion.NONE, n, cubic.elapsedTicks, cubic.t0Index,
                cubic.cubicThreshold, Math.max(minEntities, cubic.effectiveThreshold()),
                cubic.secondDifference, growth, growthThreshold, usedWindow, m, minEntities,
                cubicFactor);
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private record CubicShape(boolean convex, int elapsedTicks, int t0Index, double cubicThreshold,
                              int secondDifference) {

        private static final CubicShape NA = new CubicShape(false, 0, -1, Double.POSITIVE_INFINITY, 0);

        private double effectiveThreshold() {
            return Double.isFinite(this.cubicThreshold) ? this.cubicThreshold : 0.0d;
        }
    }

    /**
     * The cubic criterion: returns the convex-suffix measurement of the supplied series.
     *
     * <p>Requires at least {@link #MIN_SAMPLES} samples; the cubic threshold is {@link Double#POSITIVE_INFINITY}
     * when the shape is not convex (so the count comparison can never pass).
     */
    private static CubicShape analyseCubic(int[] samples, double cubicFactor) {
        int m = samples.length;
        if (m < MIN_SAMPLES) {
            return new CubicShape(false, 0, -1, Double.POSITIVE_INFINITY, 0);
        }
        int previous = clampSample(samples[m - 3]);
        int middle = clampSample(samples[m - 2]);
        int last = clampSample(samples[m - 1]);
        int firstIncrement = middle - previous;
        int lastIncrement = last - middle;
        int secondDifference = lastIncrement - firstIncrement;
        if (firstIncrement <= 0 || lastIncrement <= 0 || secondDifference <= 0) {
            return new CubicShape(false, 0, -1, Double.POSITIVE_INFINITY, secondDifference);
        }
        int start = m - 3;
        while (start > 0) {
            int a = clampSample(samples[start - 1]);
            int b = clampSample(samples[start]);
            int c = clampSample(samples[start + 1]);
            if (!(a < b && (b - a) < (c - b))) {
                break;
            }
            start--;
        }
        int t0 = Math.max(0, start - 1);
        int elapsed = m - 1 - t0;
        double cubic = cubicFactor * (double) elapsed * (double) elapsed * (double) elapsed;
        return new CubicShape(true, elapsed, t0, cubic, secondDifference);
    }

    private static int lastSample(int[] samples) {
        return samples == null || samples.length == 0 ? 0 : clampSample(samples[samples.length - 1]);
    }

    private static int clampSample(int value) {
        return Math.max(0, value);
    }

    private static int saneCount(int value) {
        return value < 0 ? 0 : value;
    }

    private static double finiteNonNegative(double value) {
        if (!Double.isFinite(value) || value < 0.0d) {
            return 0.0d;
        }
        return value;
    }

    /**
     * The effective count-type threshold of the configured criteria (the max of the absolute and cubic
     * gates at elapsed 0), for logging when no sample series exists yet.
     */
    public static double configuredThreshold(int minEntities, double cubicFactor) {
        return Math.max(minEntities > 0 ? (double) minEntities : 0.0d,
                cubicFactor > 0.0d ? cubicFactor : 0.0d);
    }
}
