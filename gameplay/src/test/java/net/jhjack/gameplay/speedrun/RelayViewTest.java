package net.jhjack.gameplay.speedrun;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import me.jfenn.bingo.api.data.BingoTeamScore;
import me.jfenn.bingo.api.data.IBingoTeam;
import org.junit.jupiter.api.Test;

class RelayViewTest {
    private static final UUID ALICE = new UUID(0, 1), BOB = new UUID(0, 2), CAROL = new UUID(0, 3);

    private record Team(String id, List<UUID> members) implements IBingoTeam {
        public String getId() { return id; }
        public List<UUID> getPlayers() { return members; }
        public BingoTeamScore getScore() { throw new AssertionError(); }
    }

    @Test
    void onlyDistinctMembersOfTheSameLiveTeamCanSwapRoles() {
        List<IBingoTeam> teams = List.of(new Team("red", List.of(CAROL)), new Team("blue", List.of(ALICE, BOB)));
        assertTrue(RelayView.teammates(teams, ALICE, BOB));
        assertTrue(RelayView.teammates(teams, BOB, ALICE));
        assertFalse(RelayView.teammates(teams, CAROL, CAROL));
        assertFalse(RelayView.teammates(teams, CAROL, BOB));
        assertFalse(RelayView.teammates(teams, ALICE, CAROL));
    }

    @Test
    void aStaleRelayQueueCannotRestoreAccessAfterLeavingOrSwitchingTeams() {
        List<IBingoTeam> teams = List.of(new Team("red", List.of(BOB, CAROL)));
        assertFalse(RelayView.teammates(teams, ALICE, BOB));
        assertFalse(RelayView.teammates(teams, BOB, ALICE));
        assertFalse(RelayView.teammates(List.of(), ALICE, BOB));
        assertFalse(RelayView.teammates(List.of(new Team("blue", List.of(ALICE)),
                new Team("red", List.of(BOB, CAROL))), ALICE, BOB));
    }
}
