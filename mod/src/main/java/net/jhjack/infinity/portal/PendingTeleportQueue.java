package net.jhjack.infinity.portal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tick-scoped FIFO queue of pending portal teleports, keyed by entity UUID.
 *
 * <h2>Why a queue instead of retrying in the portal processor</h2>
 * 26.3's {@code Entity#handlePortal} calls {@code setPortalCooldown()} <i>before</i> it asks
 * {@code Portal#getPortalDestination}. When the destination level is still missing, returning
 * {@code null} therefore burns the portal attempt: the entity is on cooldown, and
 * {@code Entity#setAsInsidePortal} only refreshes the cooldown while it keeps standing in the
 * portal. The player has to leave the portal, wait out the cooldown and walk back in — the M6a
 * "enter twice" bug. The M3b fix keeps the request here and teleports the entity from
 * {@code END_SERVER_TICK}, in the same tick in which the destination level gets created.
 *
 * <p>This class deliberately imports <b>no</b> Minecraft type: the de-duplication and draining rules
 * are unit-testable on a bare JVM. {@link PendingTeleports} owns the Minecraft-side wiring.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>one request per entity id: a second {@link #offer(UUID, Object)} before {@link #drain()}
 *       keeps the first request and returns {@code false};</li>
 *   <li>insertion order is preserved, so multiple players entering new dimensions in the same tick
 *       are handled deterministically;</li>
 *   <li>{@link #drain()} hands the batch to the caller and empties the queue, so a failed flush can
 *       never replay stale requests on a later tick.</li>
 * </ul>
 *
 * @param <T> the request payload (the Minecraft-free part is only the UUID key)
 */
public final class PendingTeleportQueue<T> {

    private final Map<UUID, T> requests = new LinkedHashMap<>();

    /**
     * Adds a request for {@code entityId} unless one is already queued.
     *
     * @return {@code true} when the request was added, {@code false} for a duplicate or a null argument
     */
    public boolean offer(UUID entityId, T request) {
        if (entityId == null || request == null) {
            return false;
        }
        if (requests.containsKey(entityId)) {
            return false;
        }
        requests.put(entityId, request);
        return true;
    }

    /**
     * Returns every queued request in insertion order and clears the queue.
     *
     * <p>The returned list is a private copy: appending to it does not affect the queue, and the
     * caller may keep it while the next tick fills the queue again.
     */
    public List<T> drain() {
        if (requests.isEmpty()) {
            return List.of();
        }
        List<T> drained = new ArrayList<>(requests.values());
        requests.clear();
        return drained;
    }

    public int size() {
        return requests.size();
    }

    public boolean isEmpty() {
        return requests.isEmpty();
    }

    public boolean contains(UUID entityId) {
        return entityId != null && requests.containsKey(entityId);
    }

    public void clear() {
        requests.clear();
    }
}
