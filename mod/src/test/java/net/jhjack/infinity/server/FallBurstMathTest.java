package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The dual-criteria burst detector of M39 ({@link FallBurstMath}).
 *
 * <h2>Why the vectors look like this</h2>
 *
 * <p>The first design of this task was cubic-only: "detect a gravity-block burst that grows as
 * O((t-t0)^3)". The second play-test evidence
 * ({@code docs/recon/87-playtest-evidence.md} §5) proves that the three real sand storms are <b>not</b>
 * cubic: each is "one huge first wave (0 → ~10,000 falling entities in 20-22 s) → bounded plateau →
 * cleanup sawtooth → decaying refill rate". A cubic-only detector would miss the storm and only react
 * at the plateau. The task therefore now implements both criteria (either one fires the kill):
 *
 * <ul>
 *   <li>(a) cubic: {@code n >= cubicFactor*elapsed^3} with a strictly convex tail,</li>
 *   <li>(b) fast onset: {@code n >= minEntities} and the net growth over the last
 *       {@code fastWindowTicks} (default 20 = 1 s) is at least {@code growthPerWindow} (default 200).</li>
 * </ul>
 *
 * <p>Tests named with "real" use the actual series shape/values from evidence §5.1: the first-wave
 * onset fires; the saturated plateau, the periodic cleanup sawtooth and the monotonically draining
 * series do not; a refill after a cleanup does fire again (the evidence's supply source was still
 * active, which is exactly the case the post-kill hold freeze exists for).
 */
class FallBurstMathTest {

    private static final int MIN = 200;
    private static final double CUBIC = 0.001d;
    private static final int GROWTH = 200;
    private static final int WINDOW = 20;

    private static FallBurstMath.Criteria dual() {
        return new FallBurstMath.Criteria(MIN, CUBIC, true, GROWTH, WINDOW);
    }

    private static FallBurstMath.Criteria cubicOnly() {
        return new FallBurstMath.Criteria(MIN, CUBIC, false, 0, 0);
    }

    // ---------------------------------------------------------------------------------------
    // (a) cubic criterion
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("(a) a perfect cubic curve fires as a cubic burst")
    void firesOnThePerfectCubicCurve() {
        // n(t) = t^3, the user's O((t-t0)^3) wording with t0 = index 0.
        int[] samples = {0, 1, 8, 27, 64, 125, 216, 343, 512};
        FallBurstMath.Detection detection = FallBurstMath.detect(samples, cubicOnly());
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.CUBIC, detection.criterion());
        assertEquals(512, detection.n());
        assertEquals(8, detection.elapsedTicks(), "t0=index 0, last index 8 -> elapsed 8");
        assertEquals(0.512d, detection.cubicThreshold(), 1e-9, "0.001 * 8^3");
        assertTrue(detection.secondDifference() > 0);

        // The cubic gate is inclusive: factor 1.0 puts the threshold exactly at the last sample.
        FallBurstMath.Detection boundary = FallBurstMath.detect(samples,
                new FallBurstMath.Criteria(MIN, 1.0d, false, 0, 0));
        assertTrue(boundary.burst(), "n == cubicThreshold must fire (inclusive)");
        assertEquals(512.0d, boundary.cubicThreshold(), 1e-9);

        // Just above the boundary is below the cubic gate.
        FallBurstMath.Detection justAbove = FallBurstMath.detect(samples,
                new FallBurstMath.Criteria(MIN, 1.2d, false, 0, 0));
        assertFalse(justAbove.burst(), "614.4 > 512: the cubic gate must reject");
        assertEquals(FallBurstMath.Reason.BELOW_CUBIC, justAbove.reason());
    }

    @Test
    @DisplayName("(b) the cubic criterion rejects linear, constant and sawtooth series")
    void theCubicCriterionRejectsNonConvexSeries() {
        int[] linear = {1000, 1100, 1200, 1300};
        FallBurstMath.Detection linearResult = FallBurstMath.detect(linear, cubicOnly());
        assertFalse(linearResult.burst(), "constant increments: not a burst");
        assertEquals(FallBurstMath.Reason.NOT_ACCELERATING, linearResult.reason());

        int[] constant = {500, 500, 500, 500};
        assertFalse(FallBurstMath.detect(constant, cubicOnly()).burst());

        int[] sawtooth = {10, 50, 20, 60};
        assertFalse(FallBurstMath.detect(sawtooth, cubicOnly()).burst(),
                "a downward step at the tail must not pass the convex test");

        int[] oneSampleShort = {1234, 4096};
        assertFalse(FallBurstMath.detect(oneSampleShort, cubicOnly()).burst(),
                "three increments are needed for the cubic test");
        assertEquals(FallBurstMath.Reason.NOT_ENOUGH_SAMPLES,
                FallBurstMath.detect(oneSampleShort, cubicOnly()).reason());
    }

    @Test
    @DisplayName("(a) a delayed cubic burst (flat then accelerating) still fires")
    void firesOnADelayedCubicBurst() {
        int[] samples = {0, 0, 0, 0, 0, 0, 0, 2000, 2400, 2976, 3800};
        FallBurstMath.Detection detection = FallBurstMath.detect(samples, cubicOnly());
        // The tail 2000/2400/2976/3800: increments 400/576/824, so increasing (convex).
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.CUBIC, detection.criterion());
        assertEquals(11, detection.samples());
    }

    // ---------------------------------------------------------------------------------------
    // (b) fast-onset criterion (the measured first wave)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("(b) the real first-wave onset fires long before the cubic shape exists")
    void firesOnTheRealFirstWaveOnset() {
        // Evidence §5.1/§5.2: 0 -> 9,847 falling entities inside 20-22 s
        // (dim_1516343260, first cleanup at 19:50:57 counted 9,847).
        int[] samples = {0, 0, 0, 0, 0, 120, 480, 1200, 2600, 4800, 9847};
        FallBurstMath.Detection detection = FallBurstMath.detect(samples, dual());
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.FAST_ONSET, detection.criterion());
        assertEquals(9847, detection.n());
        assertTrue(detection.growth() >= GROWTH, "net growth " + detection.growth());
    }

    @Test
    @DisplayName("(b) a two-sample onset already fires: the first second is enough")
    void theFastOnsetNeedsOnlyOneSecond() {
        // A burst whose first samples are consecutive: 0 then 3,000 ticking falling entities.
        FallBurstMath.Detection detection = FallBurstMath.detect(new int[] {0, 3000}, dual());
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.FAST_ONSET, detection.criterion());
        assertEquals(2, detection.samples());
        assertEquals(3000, detection.growth());

        // The same two samples are invisible to the cubic-only criterion (the old design).
        assertFalse(FallBurstMath.detect(new int[] {0, 3000}, cubicOnly()).burst(),
                "the cubic criterion alone needs the 4-sample shape and misses the onset");
    }

    @Test
    @DisplayName("(b) the real saturated/plateau series does not fire")
    void doesNotFireOnTheRealSaturatedSeries() {
        // Evidence §5.2: after the first wave the series oscillates around a bounded plateau
        // (dim_2122953629: 4,543 -> 2,280 -> 2,419 -> 5,158 -> 2,412 -> 1,233 -> 3,239 -> 1,165).
        int[] plateau = {9000, 9200, 9100, 9300, 9200, 9100};
        FallBurstMath.Detection detection = FallBurstMath.detect(plateau, dual());
        assertFalse(detection.burst(), detection.describe());
        assertEquals(100, detection.growth(), "9100 - 9000 = 100 < growth gate 200");
        // Only the absolute gate is reached (the plateau is above minEntities); the growth gate is
        // what rejects a saturated dimension that keeps its entities.
        assertFalse(FallBurstMath.detect(plateau, cubicOnly()).burst());
        assertEquals(FallBurstMath.Reason.NOT_ACCELERATING, detection.reason());
    }

    @Test
    @DisplayName("(b) the real draining series does not fire")
    void doesNotFireOnTheRealDrainingSeries() {
        // Evidence §5.1 sequence C (dim_1816623690): monotonically draining 6,122 -> ... -> 1,894.
        int[] draining = {6122, 4402, 4200, 4351, 3356, 2781, 1894};
        FallBurstMath.Detection detection = FallBurstMath.detect(draining, dual());
        assertFalse(detection.burst(), detection.describe());
        assertTrue(detection.growth() < 0, "the series drains, so net growth is negative");
        assertEquals(FallBurstMath.Reason.NOT_ACCELERATING, detection.reason());
    }

    @Test
    @DisplayName("(b) a real refill after a cleanup fires again (the supply source was still active)")
    void firesWhenTheSupplyRefillsAfterACleanup() {
        // Evidence §5.2: "cleanup then refill" happens (dim_2122953629 #3->#4 2,884 -> 5,817,
        // +102 %). The post-kill hold freeze exists exactly to close that supply.
        int[] refill = {500, 900, 1400, 2000, 2700, 3400};
        FallBurstMath.Detection detection = FallBurstMath.detect(refill, dual());
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.FAST_ONSET, detection.criterion());
        assertEquals(2900, detection.growth());

        // A cleanup sawtooth that goes back down is a plateau/deceleration, not a burst.
        int[] sawtooth = {900, 3400, 700, 1500, 600, 500};
        assertFalse(FallBurstMath.detect(sawtooth, dual()).burst(),
                "the last sample is below the sample one window ago: no fresh onset");
    }

    @Test
    @DisplayName("(b) the growth gate is inclusive and one entity below does not fire")
    void theGrowthGateIsInclusive() {
        // Window 20 covers the whole 3-sample array: growth = 2000 - 1800 = 200 exactly.
        int[] exact = {1800, 1900, 2000};
        FallBurstMath.Detection fires = FallBurstMath.detect(exact,
                new FallBurstMath.Criteria(MIN, CUBIC, true, 200, 20));
        assertTrue(fires.burst(), "growth == threshold must fire (inclusive)");
        assertFalse(FallBurstMath.detect(exact,
                new FallBurstMath.Criteria(MIN, CUBIC, true, 201, 20)).burst(),
                "growth 200 < 201 must not fire");
    }

    @Test
    @DisplayName("(c) the shared absolute gate outranks both criteria")
    void theAbsoluteGateIsMandatory() {
        int[] small = {0, 150, 199};
        FallBurstMath.Detection detection = FallBurstMath.detect(small, dual());
        assertFalse(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Reason.BELOW_MIN_ENTITIES, detection.reason());

        // n = minEntities exactly fires when the growth is satisfied.
        int[] boundary = {0, 100, 200};
        assertTrue(FallBurstMath.detect(boundary, dual()).burst(), "n == min is inclusive");
    }

    // ---------------------------------------------------------------------------------------
    // Configuration edges
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("each criterion can be switched off; both off means disabled")
    void criteriaCanBeDisabledIndividually() {
        int[] cubicShape = {0, 0, 1000, 4000};
        FallBurstMath.Criteria noFast = new FallBurstMath.Criteria(MIN, CUBIC, false, 400, 20);
        assertTrue(FallBurstMath.detect(cubicShape, noFast).burst(),
                "the cubic criterion alone still catches an accelerating onset");
        FallBurstMath.Criteria noCubic = new FallBurstMath.Criteria(MIN, 0.0d, true, 200, 20);
        assertTrue(FallBurstMath.detect(new int[] {0, 0, 3000, 3000}, noCubic).burst(),
                "the fast criterion alone still catches the first wave");
        FallBurstMath.Criteria bothOff = new FallBurstMath.Criteria(MIN, 0.0d, false, 0, 20);
        assertFalse(FallBurstMath.detect(cubicShape, bothOff).burst());
        assertEquals(FallBurstMath.Reason.DISABLED, FallBurstMath.detect(cubicShape, bothOff).reason());
    }

    @Test
    @DisplayName("a disabled positive count gate or an empty series never fires")
    void noMeasurementNeverFires() {
        FallBurstMath.Criteria zeroMin = new FallBurstMath.Criteria(0, CUBIC, true, 200, 20);
        assertFalse(FallBurstMath.detect(new int[] {0, 3000}, zeroMin).burst(),
                "minEntities <= 0 documents 'detector off', not 'any count'");
        assertFalse(FallBurstMath.detect(new int[0], dual()).burst());
        assertFalse(FallBurstMath.detect(null, dual()).burst());
    }

    @Test
    @DisplayName("negative samples are clamped and the describe body stays greppable")
    void defensiveAndDiagnosticSurface() {
        int[] negative = {0, -5, 10, 300};
        assertTrue(FallBurstMath.detect(negative, cubicOnly()).burst(),
                "a negative sample is clamped to 0, the tail is still convex and over the gate");
        FallBurstMath.Detection detection = FallBurstMath.detect(
                new int[] {0, 0, 120, 260, 700, 1500, 3200}, dual());
        String line = detection.describe();
        assertTrue(line.contains("n=3200"), line);
        assertTrue(line.contains("growth="), line);
        assertTrue(line.contains("criterion="), line);
        assertTrue(line.contains("threshold="), line);
        assertTrue(FallBurstMath.configuredThreshold(200, 0.5d) >= 200.0d);
    }
}
