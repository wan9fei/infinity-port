package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The per-level counter/window/hold core of {@link FallBurstTracker}, exercised without a
 * {@code ServerLevel} through the package-visible synthetic-key hooks (the parts that need a real
 * level — the entity tick counting, the kill scan and the {@code GravityFreezeRadius} integration —
 * are covered by construction and by the pure {@code FallBurstMath} tests).
 */
class FallBurstTrackerTest {

    private static final ResourceKey<Level> KEY = FallBurstTracker.testKey(4242);

    @BeforeEach
    void reset() {
        TuningSupport.clearOverrides();
        FallBurstTracker.clear();
    }

    @AfterEach
    void resetAfter() {
        TuningSupport.clearOverrides();
        FallBurstTracker.clear();
    }

    @Test
    @DisplayName("one begin/end pair stores exactly one sample; the duplicate RETURN/TAIL is ignored")
    void theTickLifecycleIsIdempotent() {
        FallBurstTracker.beginTick(KEY);
        FallBurstTracker.recordCount(KEY, true);
        FallBurstTracker.recordCount(KEY, true);
        FallBurstTracker.recordCount(KEY, false);
        assertFalse(FallBurstTracker.inHold(KEY));
        FallBurstTracker.endTick(KEY);
        assertEquals(2, FallBurstTracker.fallingWindow(KEY)[0],
                "the falling counter is separate from the item counter");
        assertEquals(1, FallBurstTracker.fallingWindow(KEY).length);

        assertNull(FallBurstTracker.endTick(KEY),
                "a second end without begin is the RETURN+TAIL duplicate: it must be a no-op");
        assertEquals(1, FallBurstTracker.fallingWindow(KEY).length);
    }

    @Test
    @DisplayName("the window keeps the chronological per-tick counts")
    void theWindowIsChronological() {
        int[] fallingPerTick = {0, 1, 3, 8, 20};
        for (int value : fallingPerTick) {
            FallBurstTracker.beginTick(KEY);
            for (int i = 0; i < value; i++) {
                FallBurstTracker.recordCount(KEY, true);
            }
            FallBurstTracker.endTick(KEY);
        }
        int[] window = FallBurstTracker.fallingWindow(KEY);
        assertEquals(fallingPerTick.length, window.length);
        for (int i = 0; i < fallingPerTick.length; i++) {
            assertEquals(fallingPerTick[i], window[i], "oldest first at index " + i);
        }
        assertEquals(5L, FallBurstTracker.tickIndex(KEY));
    }

    @Test
    @DisplayName("the detector only runs when the latest count reaches the absolute gate")
    void theAbsoluteGateSkipsTheShapeTest() {
        TuningSupport.override(GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY, 100);
        FallBurstTracker.beginTick(KEY);
        for (int i = 0; i < 50; i++) {
            FallBurstTracker.recordCount(KEY, true);
        }
        assertNull(FallBurstTracker.endTick(KEY),
                "50 < 100: the tracker must not even allocate a window copy");
    }

    @Test
    @DisplayName("a fast-onset wave makes endTick report a burst (the kill trigger)")
    void theFastOnsetReachesTheDetector() {
        TuningSupport.override(GuardTuning.FALLING_BURST_MIN_ENTITIES_KEY, 100);
        TuningSupport.override(GuardTuning.FALLING_BURST_CUBIC_FACTOR_KEY, 0.0d);
        TuningSupport.override(GuardTuning.FALLING_BURST_FAST_ONSET_KEY, true);
        TuningSupport.override(GuardTuning.FALLING_BURST_GROWTH_PER_WINDOW_KEY, 100);
        TuningSupport.override(GuardTuning.FALLING_BURST_FAST_WINDOW_TICKS_KEY, 5);
        int[] fallingPerTick = {0, 0, 120, 260, 400};
        FallBurstMath.Detection detection = null;
        for (int value : fallingPerTick) {
            FallBurstTracker.beginTick(KEY);
            for (int i = 0; i < value; i++) {
                FallBurstTracker.recordCount(KEY, true);
            }
            detection = FallBurstTracker.endTick(KEY);
        }
        assertNotNull(detection);
        assertTrue(detection.burst(), detection.describe());
        assertEquals(FallBurstMath.Criterion.FAST_ONSET, detection.criterion());
        assertEquals(400, detection.n());
    }

    @Test
    @DisplayName("the post-burst hold is measured in level ticks and expires exactly")
    void theHoldWindowIsTickBased() {
        FallBurstTracker.beginTick(KEY);
        FallBurstTracker.forceHold(KEY, 5);
        assertTrue(FallBurstTracker.inHold(KEY));
        for (int i = 0; i < 5; i++) {
            FallBurstTracker.beginTick(KEY);
            FallBurstTracker.endTick(KEY);
            assertTrue(FallBurstTracker.inHold(KEY), "still held at protected tick " + (i + 1));
        }
        FallBurstTracker.beginTick(KEY);
        FallBurstTracker.endTick(KEY);
        assertFalse(FallBurstTracker.inHold(KEY), "hold=5 protects exactly 5 following level ticks");

        FallBurstTracker.beginTick(KEY);
        FallBurstTracker.forceHold(KEY, 0);
        assertFalse(FallBurstTracker.inHold(KEY), "holdTicks=0 disables the protection window");
    }

    @Test
    @DisplayName("clear drops the per-level state and counters")
    void clearResetsEverything() {
        FallBurstTracker.beginTick(KEY);
        FallBurstTracker.recordCount(KEY, true);
        FallBurstTracker.endTick(KEY);
        assertNotNull(FallBurstTracker.fallingWindow(KEY));
        assertTrue(FallBurstTracker.trackedLevels() > 0);
        FallBurstTracker.clear();
        assertEquals(0, FallBurstTracker.trackedLevels());
        assertEquals(0L, FallBurstTracker.bursts());
        assertEquals(0, FallBurstTracker.fallingWindow(KEY).length);
        assertFalse(FallBurstTracker.inHold(KEY));
        assertTrue(FallBurstTracker.describeLastBurst().isEmpty());
    }
}
