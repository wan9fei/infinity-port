package net.jhjack.infinity.portal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Pure-logic tests for the M3b tick-end teleport queue.
 *
 * <p>{@link PendingTeleportQueue} exists so the de-duplication rule ("one request per entity per
 * tick, first wins") and the drain semantics ("always clear, never replay") can be tested without a
 * running server. {@link PendingTeleports} only adds Minecraft types around it.
 */
class PendingTeleportQueueTest {

    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void firstRequestForAnEntityIsAccepted() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        assertTrue(queue.offer(ALICE, "dim_1"));
        assertTrue(queue.contains(ALICE));
        assertEquals(1, queue.size());
        assertFalse(queue.isEmpty());
    }

    @Test
    void duplicateRequestKeepsTheFirstOne() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        assertTrue(queue.offer(ALICE, "first"));
        assertFalse(queue.offer(ALICE, "second"), "one entity must be queued at most once per tick");
        assertEquals(1, queue.size());
        assertEquals(List.of("first"), queue.drain());
    }

    @Test
    void drainPreservesInsertionOrder() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        queue.offer(ALICE, "alice");
        queue.offer(BOB, "bob");
        assertEquals(List.of("alice", "bob"), queue.drain());
    }

    @Test
    void drainClearsTheQueueAndAllowsARequeue() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        queue.offer(ALICE, "tick-1");
        assertEquals(List.of("tick-1"), queue.drain());
        assertTrue(queue.isEmpty());
        assertEquals(0, queue.size());
        assertTrue(queue.offer(ALICE, "tick-2"), "a later tick may queue the same entity again");
        assertEquals(List.of("tick-2"), queue.drain());
    }

    @Test
    void drainOfAnEmptyQueueIsEmptyAndRepeatable() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        assertEquals(List.of(), queue.drain());
        assertEquals(List.of(), queue.drain());
    }

    @Test
    void differentEntitiesAreIndependent() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        assertTrue(queue.offer(ALICE, "alice"));
        assertTrue(queue.offer(BOB, "bob"));
        assertEquals(2, queue.size());
        assertEquals(List.of("alice", "bob"), queue.drain());
    }

    @Test
    void nullArgumentsAreRejectedWithoutQueuing() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        assertFalse(queue.offer(null, "dim_1"));
        assertFalse(queue.offer(ALICE, null));
        assertTrue(queue.isEmpty());
    }

    @Test
    void clearDropsEverything() {
        PendingTeleportQueue<String> queue = new PendingTeleportQueue<>();
        queue.offer(ALICE, "alice");
        queue.offer(BOB, "bob");
        queue.clear();
        assertTrue(queue.isEmpty());
        assertEquals(List.of(), queue.drain());
    }
}
