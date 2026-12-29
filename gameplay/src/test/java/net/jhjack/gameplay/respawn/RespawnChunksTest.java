package net.jhjack.gameplay.respawn;

import static org.junit.jupiter.api.Assertions.*;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

class RespawnChunksTest {
    private static final Object CHUNK = new Object();

    private static LongSet keys(ChunkTrackingView view) {
        LongSet keys = new LongOpenHashSet();
        view.forEach(pos -> keys.add(pos.pack()));
        return keys;
    }

    @Test
    void stationaryRespawnRefreshesExactlyTheLandingSquareEvenAtMinimumDistance() {
        var center = new ChunkPos(-17, 23);
        for (int radius : new int[] {2, 16, 32}) {
            var view = ChunkTrackingView.of(center, radius);
            var queue = keys(view);
            var seen = RespawnChunks.snapshot(queue, view, key -> false, key -> CHUNK);
            int expected = queue.size() - 9;
            assertTrue(expected > 0);
            assertEquals(expected, RespawnChunks.reuse(seen, view, center, queue::contains,
                    key -> CHUNK, pos -> assertTrue(queue.remove(pos.pack()))));
            assertEquals(9, queue.size());
            ChunkPos.rangeClosed(center, 1).forEach(pos -> assertTrue(queue.contains(pos.pack())));
            assertEquals(0, RespawnChunks.reuse(seen, view, center, queue::contains,
                    key -> CHUNK, pos -> fail("duplicate unqueue " + pos)));
        }
    }

    @Test
    void movingAndChangingViewDistanceReusesOnlyTheIntersection() {
        var old = ChunkTrackingView.of(ChunkPos.ZERO, 16);
        var seen = RespawnChunks.snapshot(keys(old), old, key -> false, key -> CHUNK);
        var center = new ChunkPos(14, -4);
        var next = ChunkTrackingView.of(center, 8);
        var expected = keys(next);
        expected.retainAll(keys(old));
        ChunkPos.rangeClosed(center, 1).forEach(pos -> expected.remove(pos.pack()));
        assertFalse(expected.isEmpty());
        assertEquals(expected.size(), RespawnChunks.reuse(seen, next, center, key -> true,
                key -> CHUNK, pos -> assertTrue(expected.remove(pos.pack()))));
        assertTrue(expected.isEmpty());
    }

    @Test
    void distantRespawnNeedsTheEntireNewView() {
        var old = ChunkTrackingView.of(ChunkPos.ZERO, 16);
        var seen = RespawnChunks.snapshot(keys(old), old, key -> false, key -> CHUNK);
        var center = new ChunkPos(-80, 96);
        assertEquals(0, RespawnChunks.reuse(seen, ChunkTrackingView.of(center, 16), center,
                key -> true, key -> CHUNK, pos -> fail("unrelated chunk " + pos)));
    }

    @Test
    void missingClientChunksOldPendingChunksAndUnreadyChunksAreNotDelivered() {
        var old = ChunkTrackingView.of(ChunkPos.ZERO, 8);
        var present = keys(old);
        present.remove(ChunkPos.pack(2, 0));
        present.add(ChunkPos.pack(20, 0));
        var seen = RespawnChunks.snapshot(present, old, key -> key == ChunkPos.pack(3, 0),
                key -> key == ChunkPos.pack(4, 0) ? null : CHUNK);
        assertFalse(seen.containsKey(ChunkPos.pack(2, 0)));
        assertFalse(seen.containsKey(ChunkPos.pack(3, 0)));
        assertFalse(seen.containsKey(ChunkPos.pack(4, 0)));
        assertFalse(seen.containsKey(ChunkPos.pack(20, 0)));
        assertSame(CHUNK, seen.get(ChunkPos.pack(5, 0)));
    }

    @Test
    void onlyUnqueueTheSameStillReadyInstanceIfPending() {
        var view = ChunkTrackingView.of(ChunkPos.ZERO, 8);
        LongSet present = new LongOpenHashSet();
        for (int x = 2; x <= 5; x++) present.add(ChunkPos.pack(x, 0));
        var seen = RespawnChunks.snapshot(present, view, key -> false, key -> "chunk");
        assertEquals(1, RespawnChunks.reuse(seen, view, ChunkPos.ZERO,
                key -> key != ChunkPos.pack(2, 0), key -> switch (ChunkPos.getX(key)) {
                    case 3 -> new String("chunk"); // equal, but reloaded
                    case 4 -> null;
                    default -> "chunk";
                }, pos -> assertEquals(new ChunkPos(5, 0), pos)));
    }
}
