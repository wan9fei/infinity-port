package net.jhjack.infinity.server;

/**
 * The pure half of the fast strict dropped-item cleanup (M39): the schedule, the threshold and the
 * keep-rule delegation.
 *
 * <h2>Why a second item path</h2>
 *
 * <p>The M37 path ({@link PerformanceGuard}'s entity-aware branch) is a <b>last resort</b>: it only
 * runs after the guard's full 200-tick MSPT window plus {@code performanceGuardTicks} sustained
 * ticks plus the age/inside gates all passed, it requires 1,000 entities, and it keeps everything
 * within 16 blocks of a player. The 2026-11-24 play-test shows drops that lag the server long before
 * that window can react (a carpet wash produced 4,451 items; a sand/anvil collapse 2,692 falling
 * blocks while the guard was still quarantining an unrelated dimension). The user's request is
 * explicit: detect too many dropped items and clean them <b>faster and stricter</b>.
 *
 * <p>This fast path therefore:
 *
 * <ol>
 *   <li>reads the O(1) ticking-item count of the last level tick
 *       ({@link FallBurstTracker#lastItemTickCount}) once per {@code guard.itemFastIntervalTicks}
 *       (default 20 ticks = 1 s) for every dimension that has players,</li>
 *   <li>only scans the entity list (O(n)) when the count reached {@code guard.itemFastThreshold}
 *       (default 200, inclusive; a collision-check scan is exactly the 65 % hotspot of the M37 JFR
 *       profile, so an unnecessary scan is expensive),</li>
 *   <li>applies the same keep rule as M37 but with the much stricter
 *       {@code guard.itemFastKeepRadius} (default 2 blocks): a player-thrown item is always kept,
 *       and only items within two blocks of a player are kept. Everything else — washed-out blocks,
 *       generated loot, farm overflow — may go.</li>
 * </ol>
 *
 * <p>The M37 1,000/16 path stays as the fallback (it runs inside the guard's sustained episode), and
 * because the fast path runs from {@code PerformanceGuard.onEndServerTick} <b>before</b> the guard's
 * own check, it always gets the first look.
 */
public final class ItemCleanupMath {

    private ItemCleanupMath() {}

    /** Why the fast path did or did not clean a dimension. */
    public enum Reason {
        /** {@code guard.itemFastCleanup=false}. */
        DISABLED,
        /** {@code guard.itemFastThreshold<=0}. */
        THRESHOLD_DISABLED,
        /** The ticking-item count is below the (inclusive) threshold. */
        BELOW_THRESHOLD,
        /** The count reached the threshold: scan and clean now. */
        CLEAN
    }

    /** The decision of one count sample. */
    public record Plan(boolean clean, Reason reason, int count, int threshold) {

        /** Whether the caller must run the O(n) scan and cleanup. */
        public boolean shouldClean() {
            return this.clean;
        }
    }

    /**
     * The two switches must agree, exactly like the M37 branch: an explicit
     * {@code guard.itemFastCleanup=false} and a non-positive threshold both disable the fast path.
     */
    public static boolean armed(boolean enabled, int threshold) {
        return enabled && threshold > 0;
    }

    /**
     * Whether {@code tickingItems} reached the threshold. The comparison is inclusive
     * ({@code count >= threshold}), matching the M37 entity threshold and "reaches N".
     *
     * @param tickingItems the {@code ItemEntity} ticks of the last level tick; negative is clamped to 0
     */
    public static boolean overThreshold(int tickingItems, int threshold) {
        return threshold > 0 && Math.max(0, tickingItems) >= threshold;
    }

    /** The plan for one dimension's last count sample. */
    public static Plan plan(boolean enabled, int threshold, int tickingItems) {
        int count = Math.max(0, tickingItems);
        if (!enabled) {
            return new Plan(false, Reason.DISABLED, count, threshold);
        }
        if (threshold <= 0) {
            return new Plan(false, Reason.THRESHOLD_DISABLED, count, threshold);
        }
        if (count < threshold) {
            return new Plan(false, Reason.BELOW_THRESHOLD, count, threshold);
        }
        return new Plan(true, Reason.CLEAN, count, threshold);
    }

    /**
     * Whether a server tick is a check tick: {@code tick % interval == 0}.
     *
     * <p>A non-positive interval means "never" (the config clamps it to at least 1, this is the
     * defensive answer for a broken measurement). Tick 0 counts as a check tick: the first check of a
     * session happens immediately instead of after a full interval, which is when a lagging dimension
     * is most likely to be the freshly loaded one.
     */
    public static boolean due(long serverTick, int intervalTicks) {
        if (intervalTicks <= 0 || serverTick < 0L) {
            return false;
        }
        return serverTick % intervalTicks == 0L;
    }

    /**
     * The keep rule: reuses {@link GuardEntityMath#keepItem(boolean, double, int)} so the M37 pole and
     * the strict fast pole cannot drift apart. {@code playerThrown} always wins; otherwise the item is
     * kept only inside {@code keepRadius} blocks (inclusive, squared comparison).
     */
    public static boolean keepItem(boolean playerThrown, double nearestPlayerDistanceSqr,
                                   int keepRadius) {
        return GuardEntityMath.keepItem(playerThrown, nearestPlayerDistanceSqr, keepRadius);
    }
}
