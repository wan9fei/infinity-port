package net.jhjack.infinity.server;

import java.util.Locale;

/**
 * The Minecraft-free half of the M37 entity-aware branch of {@link PerformanceGuard}.
 *
 * <h2>Why this exists</h2>
 *
 * <p>Before M37 the guard had exactly one answer to sustained lag: move the players out of the lagging
 * random dimension and quarantine it. The 2026-11-23 second play-through showed that two of the most
 * frequent "lag" reports are <b>entity</b> problems, not world-content problems:
 *
 * <ul>
 *   <li>a carpet dimension whose water wash destroys thousands of carpets and turns every one of them
 *       into an {@code ItemEntity},</li>
 *   <li>a dimension whose surface is sand/anvil-like gravity content and starts tens of thousands of
 *       {@code FallingBlockEntity}s at once (the M36.7/M36.8 reports; see
 *       {@code docs/research/69-gravity-blocks-nc-update.md}).</li>
 * </ul>
 *
 * <p>Migrating the player out of such a dimension fixes nothing: the item/falling-block entities stay
 * loaded until their chunks unload, the dimension keeps costing MSPT, and the relay run is destroyed
 * (the gameplay module reacts to {@code PerformanceGuard.quarantined()} by jumping the team to a new
 * dimension). The correct first response is to remove the entities while <b>keeping the player in the
 * world</b>, and only fall back to the old migration when the lag is demonstrably not entity-caused
 * (the count is below the threshold) or the cleanup cannot remove anything.
 *
 * <h2>What is pure here</h2>
 *
 * <p>{@link GuardEntityCleanup} is the impure half: it counts and discards real Minecraft entities. The
 * three things that are actually easy to get wrong live here and are covered by
 * {@code GuardEntityMathTest}:
 *
 * <ol>
 *   <li>{@link #plan(boolean, int, Counts, int)} — the decision between {@link Action#CLEAN} and
 *       {@link Action#MIGRATE}, including the two documented fallbacks: "below the threshold => the
 *       lag is not entity-caused, migrate" and "nothing removable => cleanup cannot solve it, migrate
 *       in the same tick instead of cleaning forever".</li>
 *   <li>{@link #keepItem(boolean, double, int)} — the preservation rule for {@code ItemEntity}s: a
 *       player-thrown item is always kept (it is user-visible work), and any item within the keep
 *       radius of a player is kept as well. Everything else (washed-out blocks, generated drops,
 *       items in unobserved chunks) may go.</li>
 *   <li>{@link Summary#describe()} — the stable, greppable diagnostics string of one cleanup.</li>
 * </ol>
 *
 * <h2>Threshold semantics</h2>
 *
 * <p>An entity count reaching the threshold means "bulk entities are the plausible cause". A
 * {@code threshold <= 0} <b>disables the whole entity-aware branch</b>: the guard then always takes the
 * pre-M37 migration path. This is the documented meaning of {@code performanceGuardEntityThreshold=0}
 * (the same "0 turns it off" convention as {@code fallingBlockMaxPerTick=0}) and it is why the config
 * clamps the key to {@code 0..1_000_000}. The alternative reading — "0 means every entity reaches the
 * threshold" — would make every lagging dimension with a single dropped item attempt a cleanup, which
 * is strictly worse than the old behaviour.
 *
 * <p>Where a count is compared, the comparison is {@code total >= threshold} (the threshold is
 * inclusive) and the count is the <b>total</b> of {@code ItemEntity} + {@code FallingBlockEntity}, i.e.
 * including the entities the keep rule will preserve. The threshold describes the dimension, not the
 * cleanup: a dimension with 1,000 player-owned items and no falling blocks is still entity-heavy and
 * must be detected, it just cannot be solved by this cleanup (the "nothing removable" fallback then
 * migrates). Where a player distance is compared, the comparison is {@code distanceSqr <= radiusSqr}
 * (also inclusive), to mirror vanilla's "within radius" checks.
 */
public final class GuardEntityMath {

    /** The threshold value that disables the entity-aware branch; see the class javadoc. */
    public static final int DISABLED_THRESHOLD = 0;

    private GuardEntityMath() {}

    // ---------------------------------------------------------------------------------------
    // Counts and decision
    // ---------------------------------------------------------------------------------------

    /**
     * The entity counts of one lagging dimension at the moment the guard would fire.
     *
     * @param items   every {@code ItemEntity} in the loaded part of the dimension
     * @param falling every {@code FallingBlockEntity} in the loaded part of the dimension
     */
    public record Counts(int items, int falling) {

        public Counts {
            if (items < 0 || falling < 0) {
                throw new IllegalArgumentException(
                        "entity counts must not be negative, got items=" + items + " falling=" + falling);
            }
        }

        /** The value compared against the threshold. */
        public int total() {
            return this.items + this.falling;
        }
    }

    /** What the guard does with a lagging dimension. */
    public enum Action {
        /** Entity lag: remove the removable entities, keep the players in the dimension, reset the window. */
        CLEAN,
        /** Not entity lag (or not solvable by the cleanup): run the pre-M37 migration/quarantine path. */
        MIGRATE
    }

    /** Why {@link #plan(boolean, int, Counts, int)} chose its {@link Action}. */
    public enum Reason {
        /** The branch is switched off by {@code performanceGuardEntityCleanup=false}. */
        DISABLED,
        /** The branch is switched off by {@code performanceGuardEntityThreshold<=0}. */
        THRESHOLD_DISABLED,
        /** The entity count is below the threshold: the lag is not (mainly) entity-caused. */
        BELOW_THRESHOLD,
        /** The dimension is entity-heavy but every counted entity must be kept: cleanup cannot help. */
        NOTHING_REMOVABLE,
        /** Entity lag solved (or attributable) by removing entities. */
        ENTITY_LAG
    }

    /**
     * The complete decision for one dimension.
     *
     * @param action    what to do
     * @param reason    why, for the log line and the diagnostics
     * @param total     {@code counts.total()} at decision time
     * @param threshold the configured entity threshold (for logging even when the branch is disabled)
     * @param removable how many entities the keep rules allow removing (items + falling blocks)
     */
    public record Plan(Action action, Reason reason, int total, int threshold, int removable) {

        /** Whether this plan says "clean the entities instead of moving the players". */
        public boolean clean() {
            return this.action == Action.CLEAN;
        }

        /** Whether the cleanup was skipped because the entity branch is switched off. */
        public boolean disabled() {
            return this.reason == Reason.DISABLED || this.reason == Reason.THRESHOLD_DISABLED;
        }
    }

    /**
     * Whether the entity-aware branch is armed at all.
     *
     * <p>Both switches must agree: an explicit {@code performanceGuardEntityCleanup=false} and any
     * non-positive threshold disable it. A non-positive threshold is the documented "off" value, so
     * this is not treated as "any entity is enough" (see the class javadoc).
     */
    public static boolean armed(boolean cleanupConfigured, int threshold) {
        return cleanupConfigured && threshold > DISABLED_THRESHOLD;
    }

    /**
     * The decision between "remove entities in place" ({@link Action#CLEAN}) and the old migration path
     * ({@link Action#MIGRATE}).
     *
     * <p>The order of the fallbacks is deliberate:
     *
     * <ol>
     *   <li>branch off → migrate (the pre-M37 behaviour, byte-for-byte),</li>
     *   <li>count below the threshold → migrate: the lag is not explained by bulk entities (a normal
     *       busy farm does not reach the default 1,000 items),</li>
     *   <li>count reaches the threshold but the keep rules preserve every one of them → migrate in the
     *       same tick. Cleaning would remove nothing while resetting the lag window, i.e. it would
     *       re-trigger every window forever without ever fixing the dimension ("cleanup oscillation");
     *       the task explicitly requires the migration path here.</li>
     * </ol>
     *
     * @param cleanupConfigured the config switch (not the threshold)
     * @param threshold         the configured entity threshold; {@code <= 0} disables the branch
     * @param counts            the counted entities of this dimension
     * @param removable         how many of them the keep rules allow removing
     */
    public static Plan plan(boolean cleanupConfigured, int threshold, Counts counts, int removable) {
        int total = counts.total();
        int removableEntities = Math.max(0, removable);
        if (!cleanupConfigured) {
            return new Plan(Action.MIGRATE, Reason.DISABLED, total, threshold, removableEntities);
        }
        if (threshold <= DISABLED_THRESHOLD) {
            return new Plan(Action.MIGRATE, Reason.THRESHOLD_DISABLED, total, threshold, removableEntities);
        }
        if (total < threshold) {
            return new Plan(Action.MIGRATE, Reason.BELOW_THRESHOLD, total, threshold, removableEntities);
        }
        if (removableEntities <= 0) {
            return new Plan(Action.MIGRATE, Reason.NOTHING_REMOVABLE, total, threshold, removableEntities);
        }
        return new Plan(Action.CLEAN, Reason.ENTITY_LAG, total, threshold, removableEntities);
    }

    // ---------------------------------------------------------------------------------------
    // Keep rule
    // ---------------------------------------------------------------------------------------

    /**
     * Whether one dropped item must be preserved by the cleanup.
     *
     * <p>A player-thrown item is always preserved, no matter how far it is from anybody: it is
     * user-created work (a drop to transfer items, a death drop while the player walks back, a
     * deliberately placed item) and the whole point of the cleanup is to remove the entity flood
     * <b>without</b> destroying what a player did. Everything else is preserved only when it is within
     * the keep radius of a player, i.e. when it is visible and pickable: items outside that radius are
     * generated/washed-out content that a player cannot reach before it despawns.
     *
     * <p>{@code keepRadius <= 0} keeps only the player-thrown items (the documented meaning of
     * {@code performanceGuardEntityKeepRadius=0}).
     *
     * @param playerThrown              whether the item carries a player thrower UUID
     * @param nearestPlayerDistanceSqr  squared distance to the nearest player of that dimension;
     *                                  {@link Double#POSITIVE_INFINITY} when the dimension has no
     *                                  players (the guard only fires with players, so this is a
     *                                  defensive fallback), NaN is never "close"
     * @param keepRadius                the configured keep radius in blocks
     */
    public static boolean keepItem(boolean playerThrown, double nearestPlayerDistanceSqr, int keepRadius) {
        if (playerThrown) {
            return true;
        }
        if (keepRadius <= 0) {
            return false;
        }
        double radius = keepRadius;
        return nearestPlayerDistanceSqr <= radius * radius;
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics
    // ---------------------------------------------------------------------------------------

    /**
     * One successful cleanup, kept for the {@code /infinity perf} diagnostic line (the command file is
     * not part of this task; {@link PerformanceGuard#lastCleanupSummary()} exposes it).
     *
     * @param dimensionId the random dimension id that was cleaned
     * @param items       every {@code ItemEntity} the scan saw
     * @param falling     every {@code FallingBlockEntity} the scan saw
     * @param removed     entities actually discarded (items + falling blocks)
     * @param kept        {@code ItemEntity}s kept by the keep rule
     * @param threshold   the configured entity threshold at cleanup time
     * @param mspt        the rolling average that fired the guard, in milliseconds
     */
    /**
     * One line describing the effective policy, for {@code /infinity perf guard} and the startup log.
     *
     * <p>Written as a pure function of the two settings so the command, the log and the tests all read
     * the same sentence (a support report can quote it verbatim).
     */
    public static String describePolicy(boolean cleanupConfigured, int threshold, int keepRadius) {
        if (!cleanupConfigured) {
            return "entity cleanup is OFF (performanceGuardEntityCleanup=false): every lagging "
                    + "dimension moves its players out and is quarantined";
        }
        if (threshold <= DISABLED_THRESHOLD) {
            return "entity cleanup is configured but DISARMED (performanceGuardEntityThreshold="
                    + threshold + "): a non-positive threshold keeps the player-migration path only";
        }
        return "entity cleanup is ARMED: a lagging dimension holding >= " + threshold
                + " item + falling-block entities is cleaned instead of moving its players out "
                + "(items a player threw and items within " + keepRadius + " block(s) of a player are "
                + "kept); a lag that survives the cleanup still migrates the players";
    }

    public record Summary(int dimensionId, int items, int falling, int removed, int kept, int threshold,
                          double mspt) {

        /** The count the threshold was compared against. */
        public int total() {
            return this.items + this.falling;
        }

        /**
         * The stable, greppable body of the diagnostic line, e.g.
         * {@code items=5000 falling=120 removed=5120 kept=0 threshold=1000 mspt=74.3}.
         *
         * <p>Deliberately no dimension name here: this record only knows the numeric id, and the
         * caller ({@link PerformanceGuard}) resolves the readable name for the log and the command.
         */
        public String describe() {
            return "items=" + this.items + " falling=" + this.falling + " removed=" + this.removed
                    + " kept=" + this.kept + " threshold=" + this.threshold
                    + " mspt=" + formatMspt(this.mspt);
        }

        private static String formatMspt(double millis) {
            // Same "n/a" rule as PerformanceGuard: a broken measurement must not print NaN/Infinity.
            return Double.isFinite(millis)
                    ? String.format(Locale.ROOT, "%.1f", millis)
                    : "n/a";
        }
    }
}
