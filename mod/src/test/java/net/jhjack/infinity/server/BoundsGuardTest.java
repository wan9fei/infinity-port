package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The build-height predicate shared by the M36.8 out-of-bounds write drop and the POI update skip.
 *
 * <p>Regression guard for the 2026-11-22 00:24 log storm: a worldgen write at {@code y=-66} in a
 * {@code min_y=-64} dimension queued a POI update, {@code SectionStorage#getOrCreate} threw
 * {@code IllegalArgumentException: sectionPos out of bounds}, the server wrote 1.1 GB of stack traces
 * in 84 s and the watchdog killed the main thread inside the log flush.
 *
 * <p>No Minecraft world is needed: the predicate is pure arithmetic on the level's height accessor
 * bounds, which is exactly what both mixins pass in.
 */
class BoundsGuardTest {

    @Test
    void theHeightRangeIsHalfOpen() {
        // min_y=-64, height=384 -> inside is -64..319, 320 is the first outside block.
        assertFalse(BoundsGuard.outsideBuildHeight(-64, 384, -64));
        assertFalse(BoundsGuard.outsideBuildHeight(-64, 384, 0));
        assertFalse(BoundsGuard.outsideBuildHeight(-64, 384, 319));
        assertTrue(BoundsGuard.outsideBuildHeight(-64, 384, 320));
        // The incident: -66 and -67 are below the overworld-shaped random dimensions.
        assertTrue(BoundsGuard.outsideBuildHeight(-64, 384, -66));
        assertTrue(BoundsGuard.outsideBuildHeight(-64, 384, -67));
        assertTrue(BoundsGuard.outsideBuildHeight(-64, 384, -65));
        // A floating dimension with the old min_y=0..255 bounds behaves the same.
        assertTrue(BoundsGuard.outsideBuildHeight(0, 256, -1));
        assertFalse(BoundsGuard.outsideBuildHeight(0, 256, 0));
        assertFalse(BoundsGuard.outsideBuildHeight(0, 256, 255));
        assertTrue(BoundsGuard.outsideBuildHeight(0, 256, 256));
    }

    @Test
    void aMalformedHeightCannotWrapIntoAValidRange() {
        // A negative/garbage height must not make every y "inside"; the sum is computed in long.
        assertTrue(BoundsGuard.outsideBuildHeight(0, -1, 0));
        assertTrue(BoundsGuard.outsideBuildHeight(Integer.MIN_VALUE, 1, Integer.MIN_VALUE + 2));
        // And the largest possible extent is still arithmetic-safe.
        assertFalse(BoundsGuard.outsideBuildHeight(Integer.MAX_VALUE - 10, 10, Integer.MAX_VALUE - 1));
        assertTrue(BoundsGuard.outsideBuildHeight(Integer.MAX_VALUE - 10, 10, Integer.MAX_VALUE));
    }

    @Test
    void theTwoFixSitesUseTheSameDecision() {
        for (int y = -70; y <= 330; y++) {
            assertEquals(BoundsGuard.outsideBuildHeight(-64, 384, y),
                    BoundsGuard.shouldDropWrite(-64, 384, y), "write drop must use the common predicate");
            assertEquals(BoundsGuard.outsideBuildHeight(-64, 384, y),
                    BoundsGuard.shouldSkipPoi(-64, 384, y), "POI skip must use the common predicate");
        }
    }

    @Test
    void theEvidenceCountersStartAtZero() {
        BoundsGuard.clear();
        assertEquals(0L, BoundsGuard.droppedWrites());
        assertEquals(0L, BoundsGuard.skippedPoiUpdates());
    }
}
