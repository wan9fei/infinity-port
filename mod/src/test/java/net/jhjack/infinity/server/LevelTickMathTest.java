package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The rolling per-dimension tick-cost arithmetic of M39 ({@link LevelTickMath}).
 *
 * <p>{@link LevelTickTimer} runs inside {@code ServerLevel#tick} and cannot be unit-tested without a
 * server; the ring buffer, the rolling mean/max and the attribution share are pure and are pinned
 * here. The important properties are: an O(1) incremental sum, a correct overwrite of the oldest
 * sample, "before the window is full the mean covers only the samples seen" (a freshly built level is
 * judged on its own first tick, not diluted by an empty window), and the safe 0-not-NaN share of a
 * broken measurement.
 */
class LevelTickMathTest {

    private static final long MS = 1_000_000L;

    @Test
    @DisplayName("an empty window has no cost, and the first sample is the rolling mean")
    void theFirstSampleIsTheMean() {
        LevelTickMath.Ticker ticker = new LevelTickMath.Ticker(20);
        assertTrue(ticker.isEmpty());
        assertEquals(0.0d, ticker.rollingMillis(), 1e-9);
        assertEquals(0.0d, ticker.lastMillis(), 1e-9);
        assertEquals(0.0d, ticker.maxMillis(), 1e-9);

        ticker.add(42 * MS);
        assertEquals(1, ticker.size());
        assertEquals(20, ticker.capacity());
        assertEquals(42.0d, ticker.rollingMillis(), 1e-6);
        assertEquals(42.0d, ticker.lastMillis(), 1e-6);
        assertEquals(42.0d, ticker.maxMillis(), 1e-6);
    }

    @Test
    @DisplayName("the mean covers only the samples seen so far (not the empty capacity)")
    void theMeanIsNotDilutedBeforeTheWindowIsFull() {
        LevelTickMath.Ticker ticker = new LevelTickMath.Ticker(200);
        ticker.add(100 * MS);
        ticker.add(80 * MS);
        assertEquals(90.0d, ticker.rollingMillis(), 1e-6,
                "two 90 ms ticks must not average against 198 empty slots");
    }

    @Test
    @DisplayName("the ring overwrites the oldest sample and keeps the last/max right")
    void theRingOverwritesTheOldestSample() {
        LevelTickMath.Ticker ticker = new LevelTickMath.Ticker(3);
        ticker.add(10 * MS);
        ticker.add(20 * MS);
        ticker.add(30 * MS);
        assertEquals(20.0d, ticker.rollingMillis(), 1e-6);
        assertEquals(10 * MS, ticker.snapshot()[0], "oldest first: 10, 20, 30 (nanoseconds)");
        assertEquals(30 * MS, ticker.snapshot()[2]);

        ticker.add(40 * MS); // evicts the 10
        assertEquals(30.0d, ticker.rollingMillis(), 1e-6);
        assertEquals(40.0d, ticker.lastMillis(), 1e-6);
        assertEquals(40.0d, ticker.maxMillis(), 1e-6);
        assertEquals(20 * MS, ticker.snapshot()[0]);
        assertEquals(40 * MS, ticker.snapshot()[2]);

        ticker.add(1 * MS); // evicts the 20, and then the 30
        ticker.add(2 * MS);
        assertEquals(2.0d, ticker.lastMillis(), 1e-6);
        assertEquals(40.0d, ticker.maxMillis(), 1e-6,
                "the max is pinned to the largest retained sample; 40 was evicted by now");
        // retained: 40? no: capacity 3, last three are 40, 1, 2.
        assertEquals((40.0d + 1.0d + 2.0d) / 3.0d, ticker.rollingMillis(), 1e-6);
    }

    @Test
    @DisplayName("negative durations are clamped to 0, an illegal capacity is rejected, clear resets")
    void defensiveInputs() {
        LevelTickMath.Ticker ticker = new LevelTickMath.Ticker(2);
        ticker.add(-5 * MS);
        assertEquals(0.0d, ticker.rollingMillis(), 1e-9, "a backwards clock is 0, not negative");
        ticker.add(4 * MS);
        assertEquals(2.0d, ticker.rollingMillis(), 1e-6);
        ticker.clear();
        assertTrue(ticker.isEmpty());
        assertEquals(0.0d, ticker.rollingMillis(), 1e-9);
        assertEquals(0.0d, ticker.lastMillis(), 1e-9);

        assertThrows(IllegalArgumentException.class, () -> new LevelTickMath.Ticker(0));
        assertThrows(IllegalArgumentException.class, () -> new LevelTickMath.Ticker(-1));
    }

    @Test
    @DisplayName("nanoseconds convert to milliseconds; the share is 0..1 and never NaN")
    void conversionsAndShare() {
        assertEquals(1.5d, LevelTickMath.millis(1_500_000L), 1e-9);
        assertEquals(0.0d, LevelTickMath.millis(-1L), 1e-9);
        assertEquals(42.3d, Double.parseDouble(LevelTickMath.format(42.25d)));
        assertEquals("n/a", LevelTickMath.format(Double.NaN));
        assertEquals("n/a", LevelTickMath.format(Double.POSITIVE_INFINITY));

        assertEquals(0.75d, LevelTickMath.share(75.0d, 100.0d), 1e-9);
        assertEquals(0.0d, LevelTickMath.share(5.0d, 0.0d), 1e-9,
                "a zero sum must not become 100 % of the cost");
        assertEquals(0.0d, LevelTickMath.share(-5.0d, 100.0d), 1e-9);
        assertEquals(0.0d, LevelTickMath.share(Double.NaN, 100.0d), 1e-9);
        assertEquals(1.0d, LevelTickMath.share(200.0d, 100.0d), 1e-9, "a broken part ratio is capped");
    }

    @Test
    @DisplayName("the tracker records per-level windows and end is idempotent per begin")
    void theTrackerLifecycle() {
        LevelTickTimer.clear();
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> left =
                FallBurstTracker.testKey(1);
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> right =
                FallBurstTracker.testKey(2);
        for (int i = 0; i < 5; i++) {
            LevelTickTimer.begin(left);
            LevelTickTimer.end(left);
        }
        assertEquals(5, LevelTickTimer.windowSize(left));
        assertEquals(5, LevelTickTimer.windowSize(left), "the window is per level");
        assertTrue(LevelTickTimer.lastMillis(left) >= 0.0d);
        assertTrue(LevelTickTimer.rollingMillis(left) >= 0.0d);

        LevelTickTimer.begin(right);
        LevelTickTimer.end(right);
        LevelTickTimer.end(right); // duplicate: must be ignored
        assertEquals(1, LevelTickTimer.windowSize(right), "end without begin does not record");
        assertEquals(0, LevelTickTimer.windowSize(left) - 5);

        assertFalse(LevelTickTimer.describe(3).isEmpty());
        assertEquals(2, LevelTickTimer.trackedLevels());
        LevelTickTimer.clear();
        assertEquals(0, LevelTickTimer.trackedLevels());
        assertEquals(0L, LevelTickTimer.windowSize(left));
    }
}
