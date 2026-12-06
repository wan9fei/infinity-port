package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BingoTeamShuffleFilterTest {

    private record Entry(String name, String team) {}

    @Test
    void excludesOnlyRelayGrayPlayers() {
        assertTrue(BingoTeamShuffleFilter.isExcludedTeamName("relay_gray"));
        assertFalse(BingoTeamShuffleFilter.isExcludedTeamName("bingo_red"));
        assertFalse(BingoTeamShuffleFilter.isExcludedTeamName(null));

        List<Entry> input = List.of(
                new Entry("Alice", null),
                new Entry("Spec1", "relay_gray"),
                new Entry("Bob", "bingo_blue"),
                new Entry("Spec2", "relay_gray")
        );

        List<Entry> eligible = BingoTeamShuffleFilter.filterEligibleByTeamName(input, Entry::team);
        assertEquals(List.of(new Entry("Alice", null), new Entry("Bob", "bingo_blue")), eligible);
    }
}
