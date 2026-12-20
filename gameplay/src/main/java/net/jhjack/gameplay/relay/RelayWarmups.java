package net.jhjack.gameplay.relay;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/** One reserved ID per team, held from the first forecast until transfer or cancellation. */
final class RelayWarmups {
    private final Map<Integer, Integer> ids = new HashMap<>();
    private final Map<Integer, Integer> displayed = new HashMap<>();

    Integer id(int team) {
        return ids.get(team);
    }

    Collection<Integer> destinations() {
        return ids.values();
    }

    void reserve(int team, int id) {
        if (ids.containsKey(team) || ids.containsValue(id)) {
            throw new IllegalArgumentException("Duplicate dimension reservation");
        }
        ids.put(team, id);
    }

    void release(int team, IntConsumer cancel) {
        Integer old = ids.remove(team);
        if (old != null) cancel.accept(old);
    }

    boolean displayChanged(int team, int seconds) {
        if (seconds == 0) return displayed.remove(team) != null;
        Integer before = displayed.put(team, seconds);
        return before == null || before != seconds;
    }
}
