package net.jhjack.gameplay.bingo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.resources.Identifier;

/** Server-thread-only, scoped to one Bingo game. A criterion belongs to the team, never its runner. */
final class TeamAdvancementLedger {
    private record Goal(String team, Identifier id) {}
    record Earner(UUID player, String name) {}

    private final Map<String, Map<Identifier, Set<String>>> teams = new HashMap<>();
    private final Map<Goal, Earner> completedBy = new HashMap<>();

    boolean record(String team, Identifier id, String criterion) {
        return teams.computeIfAbsent(team, ignored -> new HashMap<>())
                .computeIfAbsent(id, ignored -> new HashSet<>()).add(criterion);
    }

    void completed(String team, Identifier id, UUID player, String name) {
        completedBy.putIfAbsent(new Goal(team, id), new Earner(player, name));
    }

    Earner earner(String team, Identifier id) {
        return completedBy.get(new Goal(team, id));
    }

    void replay(String team, BiConsumer<Identifier, String> receiver) {
        var progress = teams.get(team);
        if (progress != null) {
            progress.forEach((id, criteria) -> criteria.forEach(criterion -> receiver.accept(id, criterion)));
        }
    }

    void clear() {
        teams.clear();
        completedBy.clear();
    }

    static boolean isTask(Identifier id) {
        return "infinity_bingo".equals(id.getNamespace()) && id.getPath().startsWith("bac/");
    }
}
