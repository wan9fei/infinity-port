package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M39 attribution decision ({@link GuardAttributionMath}): the pure "who is actually guilty"
 * rule that replaces the pre-M39 "first lagging dimension with a player".
 *
 * <p>The test vectors are the ones the task names, phrased with the 2026-11-24 evidence
 * ({@code docs/recon/87-playtest-evidence.md} §4.6): a real-cost dimension A next to an innocent
 * dimension B must never send B away, and the guard must wait / clean / migrate A only.
 */
class GuardAttributionMathTest {

    private static final double MIN_SHARE = 0.25d;
    private static final double MIN_MILLIS = 20.0d;

    private static GuardAttributionMath.Candidate dim(int id, double cost, int players,
                                                      boolean settled, boolean inside,
                                                      boolean triggered, boolean pressure) {
        return new GuardAttributionMath.Candidate(id, cost, players, settled, inside, triggered,
                pressure);
    }

    private static GuardAttributionMath.Candidate ok(int id, double cost, int players) {
        return dim(id, cost, players, true, true, false, false);
    }

    private static GuardAttributionMath.Decision decide(GuardAttributionMath.Candidate... candidates) {
        return GuardAttributionMath.decide(List.of(candidates), MIN_SHARE, MIN_MILLIS);
    }

    @Test
    @DisplayName("A=300 ms / B=5 ms: the measured suspect A is migrated, B is never touched")
    void migratesTheMeasuredSuspectOnly() {
        GuardAttributionMath.Decision decision = decide(ok(1, 300.0d, 2), ok(2, 5.0d, 3));
        assertTrue(decision.migrate(), decision.describe());
        assertEquals(1, decision.targetId());
        assertEquals(1, decision.topId());
        assertEquals(300.0d, decision.topCost(), 1e-9);
        assertTrue(decision.share() > 0.9d, "share " + decision.share());
    }

    @Test
    @DisplayName("A=300 ms but one of A's players just entered: wait, and never substitute B")
    void aJustEnteredSuspectBlocksAllMigrations() {
        GuardAttributionMath.Candidate a = dim(1, 300.0d, 2, true, false, false, false);
        GuardAttributionMath.Decision decision = decide(a, ok(2, 5.0d, 3));
        assertFalse(decision.migrate(), decision.describe());
        assertFalse(decision.clean(), decision.describe());
        assertEquals(-1, decision.targetId(), "no dimension may be moved while A's gate is pending");
        assertEquals(1, decision.topId(), "the suspect is still A; it is only being waited for");
        assertEquals(GuardAttributionMath.Reason.WAITING_FOR_INSIDE, decision.reason());
        assertTrue(decision.describe().contains("top=1"), decision.describe());
    }

    @Test
    @DisplayName("the build grace gate is waited for too, not substituted")
    void theBuildGraceGateIsWaitedFor() {
        GuardAttributionMath.Candidate young = dim(1, 200.0d, 2, false, true, false, false);
        GuardAttributionMath.Decision decision = decide(young, ok(2, 10.0d, 2));
        assertFalse(decision.migrate(), decision.describe());
        assertEquals(-1, decision.targetId());
        assertEquals(GuardAttributionMath.Reason.WAITING_FOR_SETTLE, decision.reason());
    }

    @Test
    @DisplayName("A=300 ms with no players: clean A only, never migrate anybody")
    void aNoPlayerSuspectIsCleanedOnly() {
        GuardAttributionMath.Candidate a = ok(1, 300.0d, 0);
        GuardAttributionMath.Decision decision = decide(a, ok(2, 5.0d, 3));
        assertTrue(decision.clean(), decision.describe());
        assertEquals(1, decision.targetId());
        assertEquals(1, decision.topId());
        assertEquals(GuardAttributionMath.Reason.NO_PLAYERS_CLEAN_ONLY, decision.reason());
        assertFalse(decision.migrate(), "there was nobody to migrate anyway");
    }

    @Test
    @DisplayName("five comparably cheap dimensions: the top share is too small, nobody moves")
    void aCrowdOfComparableDimensionsIsNotAttributed() {
        GuardAttributionMath.Decision decision = decide(ok(1, 30.0d, 1), ok(2, 30.0d, 1),
                ok(3, 30.0d, 1), ok(4, 30.0d, 1), ok(5, 30.0d, 1));
        assertFalse(decision.acts(), decision.describe());
        assertEquals(GuardAttributionMath.Reason.AMBIGUOUS_SHARE, decision.reason());
        assertEquals(-1, decision.targetId());
        assertEquals(0.2d, decision.share(), 1e-9, "30 / 150 = 0.2 < 0.25");
        assertFalse(decision.migrate());
    }

    @Test
    @DisplayName("the top cost below minMillis is not attributable either")
    void aCheapTopIsNotAttributed() {
        GuardAttributionMath.Decision decision = decide(ok(1, 12.0d, 2), ok(2, 8.0d, 2));
        assertFalse(decision.acts(), decision.describe());
        assertEquals(GuardAttributionMath.Reason.BELOW_MIN_MILLIS, decision.reason());
        assertEquals(1, decision.topId());
        assertEquals(-1, decision.targetId());
    }

    @Test
    @DisplayName("B has 5000 drops (entity pressure) while A is the expensive one: clean B first")
    void entityPressureWinsOverCheapCost() {
        GuardAttributionMath.Candidate a = ok(1, 300.0d, 2);
        GuardAttributionMath.Candidate b = dim(2, 5.0d, 2, true, true, false, true);
        GuardAttributionMath.Decision decision = decide(a, b);
        assertTrue(decision.clean(), decision.describe());
        assertEquals(2, decision.targetId(), "the pressured dimension is cleaned, not the expensive one");
        assertEquals(1, decision.topId());
        assertEquals(GuardAttributionMath.Reason.ENTITY_PRESSURE, decision.reason());
        assertFalse(decision.migrate(), "an entity flood must not move any player");
    }

    @Test
    @DisplayName("the share and millis gates are inclusive at their exact boundaries")
    void boundaryValuesAreInclusive() {
        // Four equal dimensions: top = 25, sum = 100, share = exactly 0.25 -> pass.
        GuardAttributionMath.Decision quarter = decide(ok(1, 25.0d, 1), ok(2, 25.0d, 1),
                ok(3, 25.0d, 1), ok(4, 25.0d, 1));
        assertTrue(quarter.migrate(), "share == minShare must pass: " + quarter.describe());
        assertEquals(1, quarter.targetId(), "tie on cost: the lowest dimension id wins deterministically");
        assertEquals(0.25d, quarter.share(), 1e-9);

        // Top cost exactly 20 ms -> pass; 19.999 -> below the gate.
        GuardAttributionMath.Decision exactMillis = decide(ok(1, 20.0d, 1), ok(2, 10.0d, 1));
        assertTrue(exactMillis.migrate(), "cost == minMillis must pass");
        assertEquals(1, exactMillis.topId());
        GuardAttributionMath.Decision belowMillis = decide(ok(1, 19.999d, 1), ok(2, 10.0d, 1));
        assertFalse(belowMillis.acts());
        assertEquals(GuardAttributionMath.Reason.BELOW_MIN_MILLIS, belowMillis.reason());
    }

    @Test
    @DisplayName("an already-triggered suspect is not migrated again (one-shot quarantine)")
    void anAlreadyTriggeredSuspectIsNotMigrated() {
        GuardAttributionMath.Candidate triggered = dim(1, 300.0d, 2, true, true, true, false);
        GuardAttributionMath.Decision decision = decide(triggered, ok(2, 5.0d, 1));
        assertFalse(decision.acts(), decision.describe());
        assertEquals(GuardAttributionMath.Reason.ALREADY_TRIGGERED, decision.reason());
        assertEquals(-1, decision.targetId());
    }

    @Test
    @DisplayName("no dimensions / zero measurements / broken numbers never act")
    void emptyAndBrokenInputsNeverAct() {
        GuardAttributionMath.Decision none = GuardAttributionMath.decide(List.of(), MIN_SHARE,
                MIN_MILLIS);
        assertEquals(GuardAttributionMath.Action.NONE, none.action());
        assertEquals(GuardAttributionMath.Reason.NO_DIMENSIONS, none.reason());
        assertEquals(-1, none.targetId());

        GuardAttributionMath.Decision zeros = decide(ok(1, 0.0d, 2), ok(2, 0.0d, 2));
        assertEquals(GuardAttributionMath.Reason.NO_MEASUREMENT, zeros.reason());
        assertFalse(zeros.acts());

        // A broken measurement must not become the suspect: NaN is sanitised to 0.
        GuardAttributionMath.Decision broken = decide(
                new GuardAttributionMath.Candidate(1, Double.NaN, 2, true, true, false, false),
                ok(2, 5.0d, 2));
        assertEquals(2, broken.topId(), "NaN sanitises to 0, so the real 5 ms measurement is the top");
        assertEquals(GuardAttributionMath.Reason.BELOW_MIN_MILLIS, broken.reason());
        assertFalse(broken.acts());
    }

    @Test
    @DisplayName("pressure wins ties by the most expensive pressured dimension, deterministically")
    void pressureTiesAreDeterministic() {
        GuardAttributionMath.Decision decision = decide(
                dim(5, 40.0d, 1, true, true, false, true),
                dim(3, 40.0d, 1, true, true, false, true),
                ok(1, 900.0d, 1));
        assertTrue(decision.clean(), decision.describe());
        assertEquals(3, decision.targetId(), "same cost: the lowest pressured id is cleaned first");
        assertEquals(GuardAttributionMath.Reason.ENTITY_PRESSURE, decision.reason());

        String description = decision.describe();
        assertTrue(description.contains("top=1"), description);
        assertTrue(description.contains("share="), description);
        assertTrue(description.contains("action=clean"), description);
    }
}
