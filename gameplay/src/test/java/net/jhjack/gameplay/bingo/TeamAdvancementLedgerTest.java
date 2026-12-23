package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class TeamAdvancementLedgerTest {
    private static final Identifier TASK = Identifier.parse("infinity_bingo:bac/food");

    @Test
    void onlyPrivateCriteriaAreEligibleForRoundReset() {
        assertTrue(TeamAdvancementLedger.isTask(TASK));
        assertFalse(TeamAdvancementLedger.isTask(Identifier.parse("infinity_bingo:visit_skygrid")));
        assertFalse(TeamAdvancementLedger.isTask(Identifier.parse("infinity_bingo:backup/food")));
        assertFalse(TeamAdvancementLedger.isTask(Identifier.parse("minecraft:bac/food")));
        assertFalse(TeamAdvancementLedger.isTask(Identifier.parse("blazeandcave:food")));
    }

    @Test
    void newRunnerCanFinishAfterOriginalRunnerLeaves() {
        TeamAdvancementLedger ledger = new TeamAdvancementLedger();
        var progress = new AdvancementProgress();
        progress.update(new AdvancementRequirements(
                List.of(List.of("bread", "potato"), List.of("milk"))));
        assertTrue(ledger.record("red", TASK, "potato"));
        assertFalse(ledger.record("red", TASK, "potato"));
        ledger.replay("red", (id, criterion) -> progress.grantProgress(criterion));
        assertEquals(0.5f, progress.getPercent());
        assertFalse(progress.isDone());
        assertTrue(ledger.record("red", TASK, "milk"));
        ledger.replay("red", (id, criterion) -> progress.grantProgress(criterion));
        assertTrue(progress.isDone());
        var replacement = new AdvancementProgress();
        replacement.update(new AdvancementRequirements(
                List.of(List.of("bread", "potato"), List.of("milk"))));
        ledger.replay("red", (id, criterion) -> replacement.grantProgress(criterion));
        assertTrue(replacement.isDone());
    }

    @Test
    void scorerSurvivesImmediateHandoffAndIsScopedPerTeamAndGame() {
        TeamAdvancementLedger ledger = new TeamAdvancementLedger();
        UUID runner = UUID.randomUUID();
        ledger.completed("red", TASK, runner, "runner");
        ledger.completed("red", TASK, UUID.randomUUID(), "replacement");
        assertEquals(new TeamAdvancementLedger.Earner(runner, "runner"), ledger.earner("red", TASK));
        assertNull(ledger.earner("blue", TASK));
        ledger.clear();
        assertNull(ledger.earner("red", TASK));
    }

    @Test
    void changingTeamDoesNotImportOtherTeamsProgressAndNewGamesStartEmpty() {
        TeamAdvancementLedger ledger = new TeamAdvancementLedger();
        ledger.record("red", TASK, "apple");
        ledger.record("blue", TASK, "potato");
        List<String> received = new ArrayList<>();
        ledger.replay("blue", (id, criterion) -> received.add(criterion));
        assertEquals(List.of("potato"), received);
        received.clear();
        ledger.replay("red", (id, criterion) -> received.add(criterion));
        assertEquals(List.of("apple"), received);
        received.clear();
        ledger.clear();
        ledger.replay("blue", (id, criterion) -> received.add(criterion));
        ledger.replay("red", (id, criterion) -> received.add(criterion));
        assertTrue(received.isEmpty());
        assertTrue(ledger.record("red", TASK, "apple"));
    }
}
