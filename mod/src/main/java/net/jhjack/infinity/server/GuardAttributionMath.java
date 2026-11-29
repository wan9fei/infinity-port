package net.jhjack.infinity.server;

import java.util.List;
import java.util.Locale;

/**
 * The pure attribution decision of the guard (M39).
 *
 * <h2>The bug it decides about</h2>
 *
 * <p>Before M39 the guard migrated the <b>first</b> infinity dimension that had a player and passed
 * its gates, whenever the <b>global</b> MSPT was high. Two racing teams load two dimensions at the
 * same time; dimension A collapses (gravity blocks / item flood) and dimension B is the one whose
 * players happened to satisfy the gates first, so B is teleported and quarantined while A stays —
 * and the gameplay relay reacts to the quarantine by hop-hopping B again and again. The 2026-11-24
 * evidence in {@code docs/research/88-watchdog-cubic-burst-and-attribution.md} reproduces this exactly
 * (three innocent dimensions quarantined inside 83 s while {@code dim_2122953629} was entity-cleaned
 * seven times).
 *
 * <h2>The rule</h2>
 *
 * <p>Inputs: one {@link Candidate} per <b>built</b> infinity dimension (players or not) with the
 * rolling tick cost measured by {@link LevelTickTimer}, its player count, the guard's existing
 * gates (settled / inside long enough / already triggered) and whether it shows entity pressure
 * (a burst hold, a falling-block tide, or a ticking-item count over the fast threshold).
 *
 * <p>The decision order is deliberate:
 *
 * <ol>
 *   <li><b>entity pressure first</b>: clean the most expensive pressured dimension in place and do
 *       <b>not</b> migrate anybody. Entities are the cost; teleporting a player away does not remove
 *       them (the M37 finding), so this is the only correct first action,</li>
 *   <li><b>top cost must be measurable</b>: an empty or zero measurement never attributes anything
 *       (migrating on a 0 ms "measurement" is the original bug in another costume),</li>
 *   <li><b>{@code top < minMillis}</b> → not attributable: the expensive thing is not an infinity
 *       dimension (world save, GC, the overworld, another mod), so nobody moves,</li>
 *   <li><b>share {@code top/sum < minShare}</b> → not attributable: several dimensions cost
 *       comparably; moving one of them is a coin flip, so nobody moves ("when unsure, do not move a
 *       player"),</li>
 *   <li>an already-triggered top is left alone (the one-shot quarantine semantics; the manual
 *       {@code /infinity goto} is the way back in),</li>
 *   <li><b>a no-player suspect is cleaned only</b> (falling blocks / drops), never migrated: there is
 *       nobody to move, and the cost (forced-chunk chunk generation) needs the forced tickets
 *       released, not a teleport,</li>
 *   <li>a suspect whose gates did not pass is <b>waited for</b>, never substituted by another
 *       dimension (this is exactly the "A lags, B gets teleported" fix),</li>
 *   <li>only then: migrate <b>the suspect</b>.</li>
 * </ol>
 *
 * <p>The decision is pure (no Minecraft types) and covered by {@code GuardAttributionMathTest} with
 * the vectors the task names: A=300/B=5, the just-entered A, the no-player A, an all-cheap crowd, a
 * pressured B with an expensive A, and the gate boundaries.
 */
public final class GuardAttributionMath {

    /** What the guard does this episode. */
    public enum Action {
        /** Do nothing this tick (keep measuring; the caller must not reset the window). */
        NONE,
        /** Entity pressure: clean the target dimension in place, do not move any player. */
        CLEAN,
        /** Migrate the players of the target dimension out and quarantine it. */
        MIGRATE
    }

    /** Why the decision chose its action. */
    public enum Reason {
        /** Nothing was measured / no built infinity dimension. */
        NO_DIMENSIONS,
        /** Every measured dimension costs 0 ms; nothing to attribute. */
        NO_MEASUREMENT,
        /** A dimension shows entity pressure: clean it first, never migrate in this episode. */
        ENTITY_PRESSURE,
        /** The top dimension costs less than {@code guard.attributionMinMillis}. */
        BELOW_MIN_MILLIS,
        /** The top dimension owns less than {@code guard.attributionMinShare} of the summed cost. */
        AMBIGUOUS_SHARE,
        /** The top dimension already triggered the guard this session. */
        ALREADY_TRIGGERED,
        /** The top dimension has no players: clean entities only. */
        NO_PLAYERS_CLEAN_ONLY,
        /** The top dimension is too young (build-spike gate): wait. */
        WAITING_FOR_SETTLE,
        /** The top dimension's players have not been inside long enough: wait. */
        WAITING_FOR_INSIDE,
        /** The top dimension is the suspect and all gates passed: migrate it. */
        MIGRATE_SUSPECT
    }

    /**
     * One measured infinity dimension.
     *
     * @param dimensionId     the 20w14 id
     * @param costMillis      the rolling tick cost from {@link LevelTickTimer}
     * @param players         how many players are in the dimension right now
     * @param settled         the level is older than the build grace
     * @param insideLongEnough every player has been inside long enough
     * @param alreadyTriggered the guard already fired for this dimension this session
     * @param entityPressure  a burst hold / falling tide / item flood is present
     */
    public record Candidate(int dimensionId, double costMillis, int players, boolean settled,
                            boolean insideLongEnough, boolean alreadyTriggered,
                            boolean entityPressure) {

        public boolean hasPlayers() {
            return this.players > 0;
        }
    }

    /**
     * The complete decision for one sustained-lag episode.
     *
     * @param action      what to do
     * @param reason      why
     * @param targetId    the dimension to migrate/clean, or {@code -1} for {@link Action#NONE}
     * @param topId       the highest-cost dimension, or {@code -1} when nothing was measured
     * @param topCost     its sanitised rolling cost in milliseconds
     * @param sumCost     the summed sanitised cost of all candidates
     * @param share       {@code topCost / sumCost}, 0 when the sum is not measurable
     * @param pressuredId the highest-cost pressured dimension, or {@code -1}
     * @param minShare    the configured share gate
     * @param minMillis   the configured cost gate
     */
    public record Decision(Action action, Reason reason, int targetId, int topId, double topCost,
                           double sumCost, double share, int pressuredId, double minShare,
                           double minMillis) {

        /** Whether a player-migration must happen now. */
        public boolean migrate() {
            return this.action == Action.MIGRATE;
        }

        /** Whether an in-place entity cleanup must happen now. */
        public boolean clean() {
            return this.action == Action.CLEAN;
        }

        /** Whether any action at all is required (false = keep measuring, do not reset the window). */
        public boolean acts() {
            return this.action != Action.NONE;
        }

        /** The log body: {@code top=... cost=... share=... total=... reason=...}. */
        public String describe() {
            return "top=" + this.topId + " cost=" + format(this.topCost) + " share="
                    + format(this.share) + " total=" + format(this.sumCost)
                    + " target=" + this.targetId + " pressure=" + this.pressuredId
                    + " action=" + this.action.name().toLowerCase(Locale.ROOT)
                    + " reason=" + this.reason.name().toLowerCase(Locale.ROOT);
        }

        private static String format(double value) {
            return Double.isFinite(value) ? String.format(Locale.ROOT, "%.2f", value) : "n/a";
        }
    }

    private GuardAttributionMath() {}

    /**
     * Decides the episode.
     *
     * @param candidates every built infinity dimension (must not be {@code null}; empty allowed)
     * @param minShare   {@code guard.attributionMinShare}; non-finite/negative is treated as 0
     * @param minMillis  {@code guard.attributionMinMillis}; non-finite/negative is treated as 0
     */
    public static Decision decide(List<Candidate> candidates, double minShare, double minMillis) {
        double shareGate = sanitiseShare(minShare);
        double millisGate = sanitiseMillis(minMillis);
        int pressuredId = -1;
        int topId = -1;
        double topCost = 0.0d;
        double topSum = 0.0d;
        double pressuredCost = 0.0d;
        boolean hasPressure = false;
        if (candidates != null) {
            for (Candidate candidate : candidates) {
                if (candidate == null) {
                    continue;
                }
                double cost = sanitiseCost(candidate.costMillis());
                topSum += cost;
                if (topId == -1 || cost > topCost || (cost == topCost && candidate.dimensionId() < topId)) {
                    topId = candidate.dimensionId();
                    topCost = cost;
                }
                if (candidate.entityPressure()) {
                    if (!hasPressure || cost > pressuredCost
                            || (cost == pressuredCost && candidate.dimensionId() < pressuredId)) {
                        pressuredId = candidate.dimensionId();
                        pressuredCost = cost;
                        hasPressure = true;
                    }
                }
            }
        }
        if (topId == -1) {
            return new Decision(Action.NONE, Reason.NO_DIMENSIONS, -1, -1, 0.0d, 0.0d, 0.0d, -1,
                    shareGate, millisGate);
        }
        double share = LevelTickMath.share(topCost, topSum);
        if (topSum <= 0.0d) {
            return new Decision(Action.NONE, Reason.NO_MEASUREMENT, -1, topId, topCost, topSum, share,
                    pressuredId, shareGate, millisGate);
        }
        if (hasPressure) {
            // Entity pressure outranks every cost gate: the entities are the cost, and a teleport cannot
            // remove them. This is the first action of the new order of operations.
            return new Decision(Action.CLEAN, Reason.ENTITY_PRESSURE, pressuredId, topId, topCost,
                    topSum, share, pressuredId, shareGate, millisGate);
        }
        if (topCost < millisGate) {
            return new Decision(Action.NONE, Reason.BELOW_MIN_MILLIS, -1, topId, topCost, topSum,
                    share, -1, shareGate, millisGate);
        }
        if (share < shareGate) {
            return new Decision(Action.NONE, Reason.AMBIGUOUS_SHARE, -1, topId, topCost, topSum,
                    share, -1, shareGate, millisGate);
        }
        Candidate top = find(candidates, topId);
        if (top == null) {
            // Unreachable for a well-formed list; defensive.
            return new Decision(Action.NONE, Reason.NO_DIMENSIONS, -1, -1, 0.0d, 0.0d, 0.0d, -1,
                    shareGate, millisGate);
        }
        if (top.alreadyTriggered()) {
            return new Decision(Action.NONE, Reason.ALREADY_TRIGGERED, -1, topId, topCost, topSum,
                    share, -1, shareGate, millisGate);
        }
        if (!top.hasPlayers()) {
            return new Decision(Action.CLEAN, Reason.NO_PLAYERS_CLEAN_ONLY, topId, topId, topCost,
                    topSum, share, -1, shareGate, millisGate);
        }
        if (!top.settled()) {
            return new Decision(Action.NONE, Reason.WAITING_FOR_SETTLE, -1, topId, topCost, topSum,
                    share, -1, shareGate, millisGate);
        }
        if (!top.insideLongEnough()) {
            return new Decision(Action.NONE, Reason.WAITING_FOR_INSIDE, -1, topId, topCost, topSum,
                    share, -1, shareGate, millisGate);
        }
        return new Decision(Action.MIGRATE, Reason.MIGRATE_SUSPECT, topId, topId, topCost, topSum,
                share, -1, shareGate, millisGate);
    }

    private static Candidate find(List<Candidate> candidates, int dimensionId) {
        if (candidates == null) {
            return null;
        }
        for (Candidate candidate : candidates) {
            if (candidate != null && candidate.dimensionId() == dimensionId) {
                return candidate;
            }
        }
        return null;
    }

    /** A broken measurement is 0, not "infinitely expensive". */
    private static double sanitiseCost(double costMillis) {
        if (!Double.isFinite(costMillis) || costMillis < 0.0d) {
            return 0.0d;
        }
        return costMillis;
    }

    private static double sanitiseShare(double minShare) {
        if (!Double.isFinite(minShare) || minShare < 0.0d) {
            return 0.0d;
        }
        return minShare > 1.0d ? 1.0d : minShare;
    }

    private static double sanitiseMillis(double minMillis) {
        if (!Double.isFinite(minMillis) || minMillis < 0.0d) {
            return 0.0d;
        }
        return minMillis;
    }
}
