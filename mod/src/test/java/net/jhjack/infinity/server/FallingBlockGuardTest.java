package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.InfinityConfig;
import org.junit.jupiter.api.Test;

/**
 * The per-tick falling-block budget (M36.7).
 *
 * <p>Regression guard for the 2026-11-21 crash: a {@code caves} dimension whose ground was sand
 * started 28,559 {@code FallingBlockEntity}s at once and the watchdog killed the server. The guard
 * keeps the block in place instead of starting the fall.
 */
class FallingBlockGuardTest {

    @Test
    void theBudgetIsInclusiveAndDisablable() {
        // cost is checked *before* the start: 0..cap-1 starts are allowed
        assertFalse(FallingBlockGuard.overBudget(256, 0));
        assertFalse(FallingBlockGuard.overBudget(256, 255));
        assertTrue(FallingBlockGuard.overBudget(256, 256));
        assertTrue(FallingBlockGuard.overBudget(256, 100_000));
        // 0 turns the budget off
        assertFalse(FallingBlockGuard.overBudget(0, 0));
        assertFalse(FallingBlockGuard.overBudget(0, 1_000_000));
        // a budget of 1 allows exactly one start per tick
        assertFalse(FallingBlockGuard.overBudget(1, 0));
        assertTrue(FallingBlockGuard.overBudget(1, 1));
    }

    @Test
    void theConfigDefaultIsSaneAndBounded() {
        assertEquals(256, InfinityConfig.DEFAULT_FALLING_BLOCK_MAX_PER_TICK);
        assertEquals(256, InfinityConfig.fallingBlockMaxPerTick(),
                "the unconfigured default must be the documented 256");
        assertTrue(InfinityConfig.MAX_FALLING_BLOCK_MAX_PER_TICK >= 100_000);
        assertEquals("fallingBlockMaxPerTick", InfinityConfig.FALLING_BLOCK_MAX_PER_TICK_KEY);
        assertEquals("infinity.fallingBlockMaxPerTick",
                InfinityConfig.FALLING_BLOCK_MAX_PER_TICK_PROPERTY);
    }

    @Test
    void clearingDropsTheBookkeeping() {
        FallingBlockGuard.clear();
        assertEquals(0, FallingBlockGuard.trackedDimensions());
    }
}
