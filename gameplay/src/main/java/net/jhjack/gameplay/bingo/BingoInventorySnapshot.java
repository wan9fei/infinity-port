package net.jhjack.gameplay.bingo;

import java.util.ArrayList;
import kotlin.sequences.Sequence;

/**
 * YA Bingo 2.15.1 re-iterates its lazy player sequence for every non-permanent item objective
 * (including composite children) and once more for new captures. Each iteration expands every
 * player's nested inventory. The two passes change objective state only. Reuse the original
 * triples until this invocation returns, never across cards, ticks, or item confiscation.
 */
public final class BingoInventorySnapshot {
    private BingoInventorySnapshot() {}

    public static <T> Sequence<T> capture(Sequence<T> players) {
        var snapshot = new ArrayList<T>();
        players.iterator().forEachRemaining(snapshot::add);
        BingoObjectiveThrottle.recordSnapshot(snapshot.size());
        return snapshot::iterator;
    }
}
