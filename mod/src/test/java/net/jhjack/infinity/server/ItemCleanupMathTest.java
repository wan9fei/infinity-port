package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The fast strict dropped-item cleanup decision (M39, {@link ItemCleanupMath}).
 *
 * <p>The path is the user's "faster and stricter" replacement for the M37 1,000-entity/16-block
 * fallback: a count check every second, immediate cleanup at 200 ticking items, and a 2-block keep
 * radius. The pure part pinned here is the signal (what to do) and the shared keep rule; the scan
 * itself needs a server.
 */
class ItemCleanupMathTest {

    @Test
    @DisplayName("the fast threshold is inclusive and 0 disables the path")
    void theThresholdIsInclusive() {
        assertEquals(ItemCleanupMath.Reason.BELOW_THRESHOLD,
                ItemCleanupMath.plan(true, 200, 199).reason());
        assertFalse(ItemCleanupMath.plan(true, 200, 199).shouldClean());
        assertEquals(ItemCleanupMath.Reason.CLEAN, ItemCleanupMath.plan(true, 200, 200).reason());
        assertTrue(ItemCleanupMath.plan(true, 200, 200).shouldClean());
        assertTrue(ItemCleanupMath.plan(true, 200, 5_000).shouldClean());
        assertEquals(ItemCleanupMath.Reason.THRESHOLD_DISABLED,
                ItemCleanupMath.plan(true, 0, 10_000).reason());
        assertFalse(ItemCleanupMath.plan(true, 0, 10_000).shouldClean());
    }

    @Test
    @DisplayName("the switch disables the path before the threshold is looked at")
    void theSwitchWins() {
        assertFalse(ItemCleanupMath.plan(false, 0, 10_000).shouldClean());
        assertEquals(ItemCleanupMath.Reason.DISABLED,
                ItemCleanupMath.plan(false, 0, 10_000).reason());
        assertFalse(ItemCleanupMath.plan(false, 200, 10_000).shouldClean());
    }

    @Test
    @DisplayName("armed needs both the switch and a positive threshold")
    void armedNeedsBothSwitches() {
        assertTrue(ItemCleanupMath.armed(true, 200));
        assertFalse(ItemCleanupMath.armed(false, 200));
        assertFalse(ItemCleanupMath.armed(true, 0));
        assertFalse(ItemCleanupMath.armed(true, -1));
    }

    @Test
    @DisplayName("the check tick follows the configured interval exactly")
    void theScheduleIsAnExactTickInterval() {
        assertTrue(ItemCleanupMath.due(0L, 20), "tick 0 is a check tick: check immediately");
        assertFalse(ItemCleanupMath.due(1L, 20));
        assertFalse(ItemCleanupMath.due(19L, 20));
        assertTrue(ItemCleanupMath.due(20L, 20));
        assertTrue(ItemCleanupMath.due(40L, 20));
        assertFalse(ItemCleanupMath.due(41L, 20));
        assertTrue(ItemCleanupMath.due(7L, 7));
        assertFalse(ItemCleanupMath.due(5L, 0), "interval 0 = never");
        assertFalse(ItemCleanupMath.due(-1L, 20), "a negative tick cannot schedule anything");
    }

    @Test
    @DisplayName("the strict keep rule: player-thrown always, radius inclusive, 0 = owner only")
    void theStrictKeepRule() {
        assertTrue(ItemCleanupMath.keepItem(true, Double.POSITIVE_INFINITY, 2),
                "a player-thrown item is kept however far it is");
        assertTrue(ItemCleanupMath.keepItem(true, Double.NaN, 0));
        assertTrue(ItemCleanupMath.keepItem(false, 2.0d * 2.0d, 2),
                "exactly at the radius is kept (squared comparison, inclusive)");
        assertFalse(ItemCleanupMath.keepItem(false, 2.1d * 2.1d, 2),
                "outside the strong radius is removable");
        assertFalse(ItemCleanupMath.keepItem(false, 16.0d * 16.0d, 2),
                "the M37 16-block radius must not keep items on the fast path");
        assertFalse(ItemCleanupMath.keepItem(false, 0.0d, 0),
                "keepRadius 0 keeps only player-thrown items; contact is not enough");
        assertFalse(ItemCleanupMath.keepItem(false, Double.NaN, 2), "NaN is never 'close'");
    }

    @Test
    @DisplayName("overThreshold clamps counts and treats negatives as zero")
    void defensiveCounts() {
        assertFalse(ItemCleanupMath.overThreshold(-5, 200));
        assertTrue(ItemCleanupMath.overThreshold(200, 200));
        assertFalse(ItemCleanupMath.overThreshold(200, 0), "threshold 0 is off, not 'everything'");
        assertFalse(ItemCleanupMath.overThreshold(-5, -1), "a negative threshold is off too");
        assertFalse(ItemCleanupMath.plan(true, 200, -5).shouldClean());
        assertEquals(0, ItemCleanupMath.plan(true, 200, -5).count());
    }
}
