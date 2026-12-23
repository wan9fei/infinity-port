package net.jhjack.gameplay.bingo;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-game credit for the old C objectives. All their thresholds are in [1, 3]. */
final class TeamKillLedger {
    static final int MAX_REQUIRED = 3;
    record Earner(UUID player, String name) {}
    private record Key(String team, String entity) {}
    private static final class Progress {
        int count;
        final Earner[] earners = new Earner[MAX_REQUIRED];
    }

    private final Map<Key, Progress> entries = new HashMap<>();

    void record(String team, String entity, int amount, UUID player, String name) {
        if (amount <= 0) return;
        var progress = entries.computeIfAbsent(new Key(team, entity), ignored -> new Progress());
        if (progress.count == MAX_REQUIRED) return;
        var earner = new Earner(player, name);
        // Several kills can occur between two throttled YAMB checks. Credit the
        // player who reached the card's threshold, even if another runner took over.
        while (amount-- > 0 && progress.count < MAX_REQUIRED) {
            progress.earners[progress.count++] = earner;
        }
    }

    int count(String team, String entity) {
        Progress progress = entries.get(new Key(team, entity));
        return progress == null ? 0 : progress.count;
    }

    Earner earner(String team, String entity, int required) {
        if (required < 1 || required > MAX_REQUIRED) return null;
        Progress progress = entries.get(new Key(team, entity));
        return progress == null ? null : progress.earners[required - 1];
    }

    void clear() {
        entries.clear();
    }
}
