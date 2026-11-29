package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.InfinityConfig;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M37 entity-aware branch of the performance guard.
 *
 * <p>{@link GuardEntityCleanup} scans and discards real Minecraft entities inside a running server
 * tick, so it cannot be unit-tested. Everything that decides <em>what to do</em> is therefore pure and
 * lives in {@link GuardEntityMath}: the threshold acknowledgement, the player-drop keep rule and the
 * fallback to the pre-M37 migration path. These tests pin exactly the behaviour the config documents:
 *
 * <ul>
 *   <li>{@code performanceGuardEntityThreshold=1000} means "999 entities are a normal busy farm,
 *       1,000 are entity lag", and {@code 0} turns the branch off,</li>
 *   <li>a player-thrown item is never removed and an item within {@code keepRadius} of a player is
 *       never removed,</li>
 *   <li>below the threshold, nothing removable, or the branch switched off all mean "migrate" (the
 *       pre-M37 behaviour), never "clean forever",</li>
 *   <li>the diagnostics string stays stable and greppable because {@code /infinity perf} will print
 *       it.</li>
 * </ul>
 */
class GuardEntityMathTest {

    private static final int THRESHOLD = 1_000;
    private static final int KEEP_RADIUS = 16;

    // ---------------------------------------------------------------------------------------
    // Threshold boundary: >= means entity lag, < means "not entity lag"
    // ---------------------------------------------------------------------------------------

    @Test
    void theEntityThresholdIsInclusive() {
        GuardEntityMath.Plan below = GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(998, 1), 999);
        assertEquals(GuardEntityMath.Action.MIGRATE, below.action());
        assertEquals(GuardEntityMath.Reason.BELOW_THRESHOLD, below.reason());
        assertEquals(999, below.total());

        // exactly the threshold -> entity lag (the documented "reaches the threshold" wording)
        GuardEntityMath.Plan atThreshold = GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(1_000, 0), 1_000);
        assertEquals(GuardEntityMath.Action.CLEAN, atThreshold.action());
        assertEquals(GuardEntityMath.Reason.ENTITY_LAG, atThreshold.reason());

        // falling blocks count towards the threshold just like items
        assertEquals(GuardEntityMath.Action.CLEAN, GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(10, 990), 1_000).action());
        assertEquals(GuardEntityMath.Action.MIGRATE, GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(10, 989), 1_000).action());
    }

    @Test
    void aZeroOrNegativeThresholdDisablesTheBranch() {
        // Documented meaning of performanceGuardEntityThreshold=0: the pre-M37 migration path for
        // every lagging dimension, *not* "any entity is enough".
        GuardEntityMath.Plan zero = GuardEntityMath.plan(true, 0,
                new GuardEntityMath.Counts(50_000, 0), 50_000);
        assertEquals(GuardEntityMath.Action.MIGRATE, zero.action());
        assertEquals(GuardEntityMath.Reason.THRESHOLD_DISABLED, zero.reason());
        assertTrue(zero.disabled());

        GuardEntityMath.Plan negative = GuardEntityMath.plan(true, -5,
                new GuardEntityMath.Counts(50_000, 0), 50_000);
        assertEquals(GuardEntityMath.Action.MIGRATE, negative.action());
        assertEquals(GuardEntityMath.Reason.THRESHOLD_DISABLED, negative.reason());
    }

    @Test
    void theConfigSwitchDisablesTheBranchBeforeAnyThresholdIsLookedAt() {
        GuardEntityMath.Plan disabled = GuardEntityMath.plan(false, THRESHOLD,
                new GuardEntityMath.Counts(50_000, 0), 50_000);
        assertEquals(GuardEntityMath.Action.MIGRATE, disabled.action());
        assertEquals(GuardEntityMath.Reason.DISABLED, disabled.reason());
        assertTrue(disabled.disabled());
        assertFalse(disabled.clean());
    }

    @Test
    void armedNeedsBothTheSwitchAndAPositiveThreshold() {
        assertTrue(GuardEntityMath.armed(true, 1));
        assertTrue(GuardEntityMath.armed(true, THRESHOLD));
        assertFalse(GuardEntityMath.armed(false, THRESHOLD), "config switch off");
        assertFalse(GuardEntityMath.armed(true, 0), "zero threshold is the documented off value");
        assertFalse(GuardEntityMath.armed(true, -1));
        assertEquals(0, GuardEntityMath.DISABLED_THRESHOLD);
    }

    // ---------------------------------------------------------------------------------------
    // Fallback rules: "nothing removable" must migrate, never clean forever
    // ---------------------------------------------------------------------------------------

    @Test
    void aDimensionWhereEverythingIsKeptMigratesInTheSameTick() {
        // All 2,000 entities are player drops: the cleanup would remove nothing and reset the window,
        // i.e. re-trigger every window forever. The task requires the migration path instead.
        GuardEntityMath.Plan plan = GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(2_000, 0), 0);
        assertEquals(GuardEntityMath.Action.MIGRATE, plan.action());
        assertEquals(GuardEntityMath.Reason.NOTHING_REMOVABLE, plan.reason());
    }

    @Test
    void aBelowThresholdDimensionMigratesEvenWithRemovableEntities() {
        // 500 generated items may be removed, but they are not the cause: the lag survives a cleanup
        // and the first response must stay the old one.
        GuardEntityMath.Plan plan = GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(500, 0), 500);
        assertEquals(GuardEntityMath.Action.MIGRATE, plan.action());
        assertEquals(GuardEntityMath.Reason.BELOW_THRESHOLD, plan.reason());
    }

    @Test
    void aNegativeRemovableCountIsClampedNotTrusted() {
        // The caller can only produce non-negative numbers; defensive clamping keeps the plan sane.
        GuardEntityMath.Plan plan = GuardEntityMath.plan(true, THRESHOLD,
                new GuardEntityMath.Counts(2_000, 0), -3);
        assertEquals(GuardEntityMath.Action.MIGRATE, plan.action());
        assertEquals(0, plan.removable());
    }

    // ---------------------------------------------------------------------------------------
    // Counts
    // ---------------------------------------------------------------------------------------

    @Test
    void countsAddItemsAndFallingBlocks() {
        GuardEntityMath.Counts counts = new GuardEntityMath.Counts(4_000, 120);
        assertEquals(4_120, counts.total());
        assertEquals(0, new GuardEntityMath.Counts(0, 0).total());
        assertEquals(5, new GuardEntityMath.Counts(5, 0).total());
        assertEquals(5, new GuardEntityMath.Counts(0, 5).total());
    }

    @Test
    void negativeCountsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new GuardEntityMath.Counts(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new GuardEntityMath.Counts(0, -1));
    }

    // ---------------------------------------------------------------------------------------
    // Keep rule: player drops and items around a player survive
    // ---------------------------------------------------------------------------------------

    @Test
    void playerThrownItemsAreAlwaysKept() {
        // Far away, radius 0, no players around: still kept, because it is user-created work.
        assertTrue(GuardEntityMath.keepItem(true, 1_000_000.0, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(true, Double.POSITIVE_INFINITY, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(true, Double.NaN, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(true, 1_000_000.0, 0));
    }

    @Test
    void itemsWithinTheKeepRadiusAreKept() {
        // 15 blocks out: inside 16; the comparison is inclusive (distanceSqr <= radiusSqr, like vanilla)
        assertTrue(GuardEntityMath.keepItem(false, 15.0 * 15.0, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(false, 16.0 * 16.0, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(false, 0.0, KEEP_RADIUS));
        // 16.5 blocks out: outside
        assertFalse(GuardEntityMath.keepItem(false, 16.5 * 16.5, KEEP_RADIUS));
        assertFalse(GuardEntityMath.keepItem(false, 1_000.0 * 1_000.0, KEEP_RADIUS));
    }

    @Test
    void theKeepRadiusIsExpressedInBlocksNotBlocksSquared() {
        // A 1,024 value would be "radius 32" if the caller passed the radius itself: the function
        // squares it, so 1,024.0 (32 blocks) must be outside 16.
        assertFalse(GuardEntityMath.keepItem(false, 1_024.0, KEEP_RADIUS));
        assertTrue(GuardEntityMath.keepItem(false, 1_024.0, 32));
    }

    @Test
    void aZeroKeepRadiusKeepsOnlyPlayerOwnedItems() {
        assertFalse(GuardEntityMath.keepItem(false, 0.0, 0),
                "documented performanceGuardEntityKeepRadius=0: keep only the player-owned drops");
        assertFalse(GuardEntityMath.keepItem(false, 1.0, -1));
        assertTrue(GuardEntityMath.keepItem(true, 1_000_000.0, 0));
    }

    @Test
    void anUnknownNearestPlayerIsNeverClose() {
        // No player in the dimension (defensive: the guard never fires there) and NaN distances.
        assertFalse(GuardEntityMath.keepItem(false, Double.POSITIVE_INFINITY, KEEP_RADIUS));
        assertFalse(GuardEntityMath.keepItem(false, Double.NaN, KEEP_RADIUS));
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    @Test
    void theSummaryDescribesTheStableDiagnosticFields() {
        GuardEntityMath.Summary summary =
                new GuardEntityMath.Summary(12, 5_000, 120, 5_120, 0, THRESHOLD, 74.3);
        assertEquals(5_120, summary.total());
        assertEquals("items=5000 falling=120 removed=5120 kept=0 threshold=1000 mspt=74.3",
                summary.describe());
    }

    @Test
    void theSummaryFormatsABrokenMeasurementAsNotAvailable() {
        // Same "n/a" rule as PerformanceGuard: a broken measurement must not print NaN/Infinity.
        String broken = new GuardEntityMath.Summary(1, 2, 0, 2, 0, THRESHOLD, Double.NaN).describe();
        assertTrue(broken.endsWith("mspt=n/a"), broken);
        String infinite =
                new GuardEntityMath.Summary(1, 2, 0, 2, 0, THRESHOLD, Double.POSITIVE_INFINITY)
                        .describe();
        assertTrue(infinite.endsWith("mspt=n/a"), infinite);
    }

    // ---------------------------------------------------------------------------------------
    // The M37 config contract (lead wrote the keys into InfinityConfig)
    // ---------------------------------------------------------------------------------------

    @Test
    void theEntityCleanupConfigDefaultsMatchTheDocumentedM37Contract() {
        assertEquals("performanceGuardEntityCleanup",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_CLEANUP_KEY);
        assertEquals("infinity.performanceGuardEntityCleanup",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_CLEANUP_PROPERTY);
        assertTrue(InfinityConfig.performanceGuardEntityCleanup(),
                "the M37 entity-aware branch is on by default");

        assertEquals("performanceGuardEntityThreshold",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_THRESHOLD_KEY);
        assertEquals("infinity.performanceGuardEntityThreshold",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_THRESHOLD_PROPERTY);
        assertEquals(1_000, InfinityConfig.DEFAULT_PERFORMANCE_GUARD_ENTITY_THRESHOLD);
        assertEquals(1_000, InfinityConfig.performanceGuardEntityThreshold());
        assertTrue(InfinityConfig.MAX_PERFORMANCE_GUARD_ENTITY_THRESHOLD >= 1_000);

        assertEquals("performanceGuardEntityKeepRadius",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_KEY);
        assertEquals("infinity.performanceGuardEntityKeepRadius",
                InfinityConfig.PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS_PROPERTY);
        assertEquals(16, InfinityConfig.DEFAULT_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS);
        assertEquals(16, InfinityConfig.performanceGuardEntityKeepRadius());
        assertTrue(InfinityConfig.MAX_PERFORMANCE_GUARD_ENTITY_KEEP_RADIUS >= 256);
    }
}
