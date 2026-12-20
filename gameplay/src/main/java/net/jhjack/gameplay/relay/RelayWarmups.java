package net.jhjack.gameplay.relay;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

/** One reserved ID per team, held from the first forecast until transfer or cancellation. */
final class RelayWarmups {
    private static final int RENEW_TICKS = 100;
    private final Map<Integer, Integer> ids = new HashMap<>();
    private final Map<Integer, Integer> requestedAt = new HashMap<>();
    private final Map<Integer, Integer> displayed = new HashMap<>();
    private final Set<Integer> waiting = new HashSet<>();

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
        requestedAt.remove(team);
        waiting.remove(team);
        displayed.remove(team);
        if (old != null) cancel.accept(old);
    }

    /** Keep the original ID alive through a full 60-second forecast and the ready timeout. */
    boolean requestDue(int team, int tick, boolean command) {
        if (!ids.containsKey(team)) return false;
        Integer last = requestedAt.get(team);
        if (last != null && (last == tick || (!command && tick - last < RENEW_TICKS))) return false;
        requestedAt.put(team, tick);
        return true;
    }

    boolean isWaiting(int team) {
        return waiting.contains(team);
    }

    /** This is a team-local destination wait, independent of Relay's global disconnect freeze. */
    boolean waitingChanged(int team, boolean value) {
        if (!value) return waiting.remove(team);
        return ids.containsKey(team) && waiting.add(team);
    }

    boolean displayChanged(int team, int seconds) {
        if (seconds == 0) return displayed.remove(team) != null;
        Integer before = displayed.put(team, seconds);
        return before == null || before != seconds;
    }
}
