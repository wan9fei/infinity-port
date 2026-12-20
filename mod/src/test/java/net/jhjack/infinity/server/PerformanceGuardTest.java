package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the performance guard.
 *
 * <p>{@link PerformanceGuard} itself teleports players and edits {@code MinecraftServer.levels}, so it
 * needs a running server. Everything that decides <em>whether</em> it acts was therefore extracted
 * into {@link PerformanceGuardMath}: the rolling average, the sustained-threshold rule and the
 * one-shot quarantine book. These tests pin exactly the behaviour the config documents:
 *
 * <ul>
 *   <li>{@code performanceGuardMspt=50} means "50.0 ms is healthy, 50.1 ms is not",</li>
 *   <li>a single bad tick never triggers; {@code performanceGuardTicks=100} consecutive bad ticks
 *       do,</li>
 *   <li>a dimension can be quarantined once per session, and a manual release does not re-arm it.</li>
 * </ul>
 */
class PerformanceGuardTest {

    @Test
    void usesCurrentVanillaSampleAcrossRingWrapWithoutTickPacing() {
        long[] ring = { 9_000_000L, 5_000_000L, 63_000_000L };
        assertEquals(63_000_000L, PerformanceGuardMath.completedTickNanos(ring, 2));
        assertEquals(9_000_000L, PerformanceGuardMath.completedTickNanos(ring, 3));
        assertEquals(5_000_000L, PerformanceGuardMath.completedTickNanos(ring, 4));
    }

    /**
     * The guard's rolling window ({@code PerformanceGuard.WINDOW_TICKS}). Duplicated here so this
     * test only loads {@link PerformanceGuardMath} — {@link PerformanceGuard} references Minecraft
     * types and has no business in a pure unit test.
     */
    private static final int WINDOW_TICKS = 200;

    private static final double THRESHOLD = 50.0;
    private static final int REQUIRED = 100;

    // ---------------------------------------------------------------------------------------
    // Rolling window
    // ---------------------------------------------------------------------------------------

    @Test
    void emptyWindowHasZeroAverage() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(200);
        assertEquals(0, window.size());
        assertTrue(window.isEmpty());
        assertEquals(0.0, window.averageMillis());
    }

    @Test
    void averageCoversOnlyTheSamplesSeenSoFar() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(4);
        window.add(millis(10));
        window.add(millis(30));
        assertEquals(2, window.size());
        assertEquals(4, window.capacity());
        assertEquals(20.0, window.averageMillis(), 1.0e-9);
    }

    @Test
    void fullWindowAveragesAllSamples() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(3);
        window.add(millis(10));
        window.add(millis(20));
        window.add(millis(60));
        assertEquals(3, window.size());
        assertEquals(30.0, window.averageMillis(), 1.0e-9);
    }

    @Test
    void ringBufferDropsTheOldestSampleFirst() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(3);
        window.add(millis(1000));   // the spike
        window.add(millis(10));
        window.add(millis(10));
        window.add(millis(10));     // the spike must be gone now
        assertEquals(3, window.size());
        assertArrayEquals(new long[] {millis(10), millis(10), millis(10)}, window.snapshot());
        assertEquals(10.0, window.averageMillis(), 1.0e-9);
    }

    @Test
    void snapshotIsOldestFirstAfterWrapping() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(3);
        for (int i = 1; i <= 5; i++) {
            window.add(millis(i));
        }
        assertArrayEquals(new long[] {millis(3), millis(4), millis(5)}, window.snapshot());
    }

    @Test
    void negativeDurationsAreClampedToZero() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(2);
        window.add(-500);
        assertEquals(0.0, window.averageMillis());
    }

    @Test
    void clearResetsTheWindow() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(2);
        window.add(millis(100));
        window.add(millis(100));
        window.clear();
        assertEquals(0, window.size());
        assertEquals(0.0, window.averageMillis());
        window.add(millis(40));
        assertEquals(40.0, window.averageMillis(), 1.0e-9);
    }

    @Test
    void nonPositiveCapacityIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PerformanceGuardMath.Window(0));
        assertThrows(IllegalArgumentException.class, () -> new PerformanceGuardMath.Window(-1));
    }

    // ---------------------------------------------------------------------------------------
    // Consecutive-tick counter and threshold comparison
    // ---------------------------------------------------------------------------------------

    @Test
    void counterIncrementsWhileOverTheThreshold() {
        int consecutive = 0;
        for (int i = 0; i < 5; i++) {
            consecutive = PerformanceGuardMath.advance(consecutive, millis(60), THRESHOLD);
        }
        assertEquals(5, consecutive);
    }

    @Test
    void counterResetsOnACleanTick() {
        int consecutive = 42;
        consecutive = PerformanceGuardMath.advance(consecutive, millis(10), THRESHOLD);
        assertEquals(0, consecutive, "a single fast tick must break the sustained period");
    }

    @Test
    void tickExactlyAtTheThresholdIsHealthy() {
        // 50.0 ms is the documented default "healthy" boundary: the comparison is strictly greater.
        assertEquals(0, PerformanceGuardMath.advance(0, millis(50.0), THRESHOLD));
        assertEquals(1, PerformanceGuardMath.advance(0, millis(50.1), THRESHOLD));
        assertFalse(PerformanceGuardMath.tickOverThreshold(millis(50.0), THRESHOLD));
        assertTrue(PerformanceGuardMath.tickOverThreshold(millis(50.000_001), THRESHOLD));
    }

    // ---------------------------------------------------------------------------------------
    // Sustained rule
    // ---------------------------------------------------------------------------------------

    @Test
    void sustainedNeedsBothTheAverageAndTheConsecutiveRun() {
        assertTrue(PerformanceGuardMath.sustained(REQUIRED, 60.0, THRESHOLD, REQUIRED));
        assertFalse(PerformanceGuardMath.sustained(REQUIRED - 1, 60.0, THRESHOLD, REQUIRED),
                "99 laggy ticks are not 100");
        assertFalse(PerformanceGuardMath.sustained(REQUIRED, 50.0, THRESHOLD, REQUIRED),
                "a 50.0 ms average is exactly the threshold, not above it");
    }

    @Test
    void sustainedWithZeroRequiredTicksOnlyChecksTheAverage() {
        assertTrue(PerformanceGuardMath.sustained(0, 51.0, THRESHOLD, 0));
        assertFalse(PerformanceGuardMath.sustained(0, 49.0, THRESHOLD, 0));
    }

    @Test
    void shouldTriggerHonoursEveryGate() {
        assertTrue(PerformanceGuardMath.shouldTrigger(
                true, false, true, REQUIRED, 60.0, THRESHOLD, REQUIRED));
        assertFalse(PerformanceGuardMath.shouldTrigger(
                false, false, true, REQUIRED, 60.0, THRESHOLD, REQUIRED), "guard disabled");
        assertFalse(PerformanceGuardMath.shouldTrigger(
                true, true, true, REQUIRED, 60.0, THRESHOLD, REQUIRED), "already fired once");
        assertFalse(PerformanceGuardMath.shouldTrigger(
                true, false, false, REQUIRED, 60.0, THRESHOLD, REQUIRED), "nobody in a dimension");
        assertFalse(PerformanceGuardMath.shouldTrigger(
                true, false, true, REQUIRED - 1, 60.0, THRESHOLD, REQUIRED), "not sustained yet");
        assertFalse(PerformanceGuardMath.shouldTrigger(
                true, false, true, REQUIRED, 49.9, THRESHOLD, REQUIRED), "average below threshold");
    }

    // ---------------------------------------------------------------------------------------
    // One-shot quarantine
    // ---------------------------------------------------------------------------------------

    @Test
    void firstQuarantineOfADimensionFires() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        assertTrue(book.canTrigger(7));
        assertTrue(book.quarantine(7));
        assertTrue(book.isQuarantined(7));
        assertTrue(book.hasTriggered(7));
        assertFalse(book.canTrigger(7));
        assertEquals(java.util.Set.of(7), book.quarantined());
    }

    @Test
    void dimensionsAreIndependent() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        assertTrue(book.quarantine(1));
        assertTrue(book.quarantine(2));
        assertTrue(book.isQuarantined(1));
        assertTrue(book.isQuarantined(2));
        assertFalse(book.isQuarantined(3));
        assertEquals(java.util.Set.of(1, 2), book.quarantined());
    }

    @Test
    void manualReleaseLiftsTheQuarantineButNotTheOneShotMarker() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        assertTrue(book.quarantine(9));

        assertTrue(book.release(9), "the manual /infinity goto path lifts the quarantine");
        assertFalse(book.isQuarantined(9));
        assertTrue(book.hasTriggered(9), "the guard must remember it fired for this dimension");
        assertFalse(book.canTrigger(9), "one shot per dimension per session, even after a release");
        assertFalse(book.quarantine(9), "a released dimension cannot be quarantined again");
        assertFalse(book.isQuarantined(9));
    }

    @Test
    void releasingAnUnknownDimensionIsANoop() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        assertFalse(book.release(1234));
        assertTrue(book.canTrigger(1234));
    }

    @Test
    void quarantinedSnapshotIsAReadOnlyCopy() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        book.quarantine(3);
        java.util.Set<Integer> snapshot = book.quarantined();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add(4));
        assertTrue(book.quarantine(4));
        assertEquals(java.util.Set.of(3), snapshot, "the snapshot is not a live view");
    }

    @Test
    void clearStartsANewSession() {
        PerformanceGuardMath.QuarantineBook book = new PerformanceGuardMath.QuarantineBook();
        assertTrue(book.quarantine(5));
        book.clear();
        assertFalse(book.hasTriggered(5));
        assertTrue(book.canTrigger(5));
        assertTrue(book.quarantine(5));
    }

    // ---------------------------------------------------------------------------------------
    // End-to-end decision, the way PerformanceGuard drives it
    // ---------------------------------------------------------------------------------------

    @Test
    void oneHundredSixtyMillisecondTicksTriggerTheGuard() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(WINDOW_TICKS);
        int consecutive = 0;
        for (int i = 0; i < REQUIRED; i++) {
            long tick = millis(60);
            window.add(tick);
            consecutive = PerformanceGuardMath.advance(consecutive, tick, THRESHOLD);
        }
        assertTrue(PerformanceGuardMath.shouldTrigger(true, false, true, consecutive,
                window.averageMillis(), THRESHOLD, REQUIRED));
    }

    @Test
    void aShortSpikeFollowedByHealthyTicksDoesNotTrigger() {
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(WINDOW_TICKS);
        int consecutive = 0;
        for (int i = 0; i < 20; i++) {
            long tick = millis(400);    // a 20-tick stall, e.g. a world save
            window.add(tick);
            consecutive = PerformanceGuardMath.advance(consecutive, tick, THRESHOLD);
        }
        for (int i = 0; i < 150; i++) {
            long tick = millis(8);
            window.add(tick);
            consecutive = PerformanceGuardMath.advance(consecutive, tick, THRESHOLD);
        }
        assertFalse(PerformanceGuardMath.shouldTrigger(true, false, true, consecutive,
                window.averageMillis(), THRESHOLD, REQUIRED), "the spike aged out of both gates");
    }

    @Test
    void nanosToMillisMatchesTheUnitSystem() {
        assertEquals(1.0, PerformanceGuardMath.nanosToMillis(1_000_000L), 1.0e-12);
        assertEquals(50.0, PerformanceGuardMath.nanosToMillis(50_000_000L), 1.0e-12);
        assertEquals(0.0, PerformanceGuardMath.nanosToMillis(0L), 1.0e-12);
    }

    // ---------------------------------------------------------------------------------------
    // Build-spike rule
    // ---------------------------------------------------------------------------------------

    @Test
    void aFreshLevelIsNotSettled() {
        int grace = PerformanceGuardMath.IGNORE_BUILD_TICKS;
        assertEquals(200, grace, "one rolling window: the build spike must age out of it");
        assertFalse(PerformanceGuardMath.settled(0, grace), "just built");
        assertFalse(PerformanceGuardMath.settled(grace - 1, grace), "one tick too young");
        assertTrue(PerformanceGuardMath.settled(grace, grace), "the spike is out of the window");
        assertTrue(PerformanceGuardMath.settled(grace + 1, grace));
    }

    @Test
    void anUnknownLevelIsTreatedAsOld() {
        // Long.MAX_VALUE is the "no build record this session" marker: such a level cannot carry a
        // build spike, so it must never be held back by the grace period.
        assertTrue(PerformanceGuardMath.settled(Long.MAX_VALUE, PerformanceGuardMath.IGNORE_BUILD_TICKS));
    }

    @Test
    void theBuildRuleCanBeDisabledWithANonPositiveGrace() {
        assertTrue(PerformanceGuardMath.settled(0, 0));
        assertTrue(PerformanceGuardMath.settled(-5, 0), "negative ages are still settled when disabled");
    }

    @Test
    void playersMustHaveBeenInsideLongEnough() {
        assertFalse(PerformanceGuardMath.insideLongEnough(0, REQUIRED));
        assertFalse(PerformanceGuardMath.insideLongEnough(REQUIRED - 1, REQUIRED));
        assertTrue(PerformanceGuardMath.insideLongEnough(REQUIRED, REQUIRED));
        assertTrue(PerformanceGuardMath.insideLongEnough(1, 0), "disabled rule");
    }

    @Test
    void anUnsettledDimensionNeverTriggers() {
        assertFalse(PerformanceGuardMath.shouldTrigger(
                        true, false, true, REQUIRED, 60.0, THRESHOLD, REQUIRED, false),
                "the dimension was just built: the lag is its build cost, not its content");
        assertTrue(PerformanceGuardMath.shouldTrigger(
                true, false, true, REQUIRED, 60.0, THRESHOLD, REQUIRED, true));
    }

    @Test
    void aThirtySecondBuildTickCannotQuarantineTheDimensionItBuilt() {
        // The guard's tick loop, reduced to its arithmetic: the build tick is dropped from the window
        // entirely, then the grace period keeps the dimension out of judgement for 200 ticks.
        int grace = PerformanceGuardMath.IGNORE_BUILD_TICKS;
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(WINDOW_TICKS);
        int consecutive = 0;
        long age = 0;

        // tick 0: the level is built -> 30 s tick, dropped (window.clear() + counter reset).
        window.clear();
        consecutive = 0;
        for (int tick = 1; tick <= grace + REQUIRED; tick++) {
            age = tick;
            long duration = millis(8);          // a healthy dimension afterwards
            window.add(duration);
            consecutive = PerformanceGuardMath.advance(consecutive, duration, THRESHOLD);
            boolean settled = PerformanceGuardMath.settled(age, grace);
            assertFalse(PerformanceGuardMath.shouldTrigger(
                            true, false, true, consecutive, window.averageMillis(), THRESHOLD,
                            REQUIRED, settled && PerformanceGuardMath.insideLongEnough(age, REQUIRED)),
                    "tick " + tick + " must not fire");
        }
        assertTrue(age > grace, "the loop covered the whole grace period");
    }

    @Test
    void aGenuinelyLaggingDimensionStillFiresAfterTheGracePeriod() {
        int grace = PerformanceGuardMath.IGNORE_BUILD_TICKS;
        PerformanceGuardMath.Window window = new PerformanceGuardMath.Window(WINDOW_TICKS);
        int consecutive = 0;
        boolean fired = false;
        for (int tick = 1; tick <= grace + REQUIRED + WINDOW_TICKS; tick++) {
            long duration = millis(60);
            window.add(duration);
            consecutive = PerformanceGuardMath.advance(consecutive, duration, THRESHOLD);
            boolean settled = PerformanceGuardMath.settled(tick, grace)
                    && PerformanceGuardMath.insideLongEnough(tick, REQUIRED);
            if (PerformanceGuardMath.shouldTrigger(true, false, true, consecutive,
                    window.averageMillis(), THRESHOLD, REQUIRED, settled)) {
                fired = true;
                assertTrue(tick >= grace, "must not fire before the grace period (tick " + tick + ")");
                break;
            }
        }
        assertTrue(fired, "a dimension that keeps the server at 60 ms must still be quarantined");
    }

    /** Milliseconds as nanoseconds, the unit the guard measures ticks in. */
    private static long millis(double milliseconds) {
        return (long) (milliseconds * 1_000_000.0);
    }
}
