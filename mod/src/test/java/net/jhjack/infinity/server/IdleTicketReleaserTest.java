package net.jhjack.infinity.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.InfinityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The M38 idle forced-chunk release decision.
 *
 * <h2>What this pins</h2>
 * The 2026-11-23 100-hop relay stress test measured the live server growing by ~105 MB per visited
 * dimension, with {@code levels} strictly {@code 20 + hops} and the class histogram dominated by
 * {@code LevelChunkSection}/{@code PalettedContainer}/{@code SavedTick}. The root cause is a
 * <b>permanent</b> forced-chunk ticket per arrival: in 26.3 a forced chunk is ticket level 31 with no
 * timeout and {@code ChunkLevel.MAX_LEVEL} is 44, so one ticket pins a 27x27 square of
 * {@code ChunkHolder}s (729 holders) that each pre-allocate a full-height section array.
 *
 * <p>{@link IdleTicketReleaser} drops those tickets once a dimension has been empty long enough. The
 * rules asserted here are the ones that keep it from thrashing (a player who steps out for a moment
 * must not make the dimension reload) and from storming the unload queue (one dimension per tick).
 */
class IdleTicketReleaserTest {
    @Test
    void preserveSmallQueuesAndMakeProgressWithNoTimeLeft() {
        assertEquals(0, IdleTicketReleaser.forcedUnloads(0));
        assertEquals(7, IdleTicketReleaser.forcedUnloads(7));
        assertEquals(12, IdleTicketReleaser.forcedUnloads(1481));
        int excess = 1481;
        for (int tick = 0; tick < 124; tick++) excess -= IdleTicketReleaser.forcedUnloads(excess);
        assertEquals(0, excess);
    }


    @Test
    @DisplayName("the empty counter resets the moment a player is inside")
    void theEmptyCounterResetsWhenSomebodyIsInside() {
        assertEquals(1, IdleTicketReleaser.advance(0, true));
        assertEquals(2, IdleTicketReleaser.advance(1, true));
        assertEquals(600, IdleTicketReleaser.advance(599, true));
        assertEquals(0, IdleTicketReleaser.advance(600, false),
                "a dimension with a player must be treated as freshly occupied");
        assertEquals(0, IdleTicketReleaser.advance(0, false));
        // Saturation, so a dimension that stays empty for years cannot overflow the counter.
        assertEquals(Integer.MAX_VALUE,
                IdleTicketReleaser.advance(Integer.MAX_VALUE, true));
    }

    @Test
    @DisplayName("a release needs the threshold, forced tickets, and no release in this empty spell")
    void theReleaseNeedsTheThreshold() {
        // Not empty long enough.
        assertFalse(IdleTicketReleaser.shouldRelease(599, 600, 729, false));
        // Exactly at the threshold.
        assertTrue(IdleTicketReleaser.shouldRelease(600, 600, 729, false));
        assertTrue(IdleTicketReleaser.shouldRelease(601, 600, 729, false));
        // Nothing to release: do not spend the one-release-per-tick budget.
        assertFalse(IdleTicketReleaser.shouldRelease(10_000, 600, 0, false));
        // Already drained in this empty spell: a queued teleport may force a chunk again, and the next
        // release has to wait for a new empty spell instead of fighting it.
        assertFalse(IdleTicketReleaser.shouldRelease(10_000, 600, 729, true));
        // A degenerate threshold must behave like 1, never like "always true at 0 ticks".
        assertTrue(IdleTicketReleaser.shouldRelease(1, 0, 1, false));
        assertFalse(IdleTicketReleaser.shouldRelease(0, 0, 1, false));
        assertTrue(IdleTicketReleaser.shouldRelease(1, -5, 1, false));
    }

    @Test
    @DisplayName("the shipped defaults are safe: on, and 30 seconds of emptiness")
    void theDefaultsAreSafe() {
        assertEquals("releaseIdleForcedChunks", InfinityConfig.RELEASE_IDLE_FORCED_CHUNKS_KEY);
        assertEquals("infinity.releaseIdleForcedChunks",
                InfinityConfig.RELEASE_IDLE_FORCED_CHUNKS_PROPERTY);
        assertEquals("idleForcedChunkReleaseTicks", InfinityConfig.IDLE_FORCED_CHUNK_RELEASE_TICKS_KEY);
        assertEquals("infinity.idleForcedChunkReleaseTicks",
                InfinityConfig.IDLE_FORCED_CHUNK_RELEASE_TICKS_PROPERTY);
        assertEquals(600, InfinityConfig.DEFAULT_IDLE_FORCED_CHUNK_RELEASE_TICKS,
                "30 s: far below a 1-minute relay turn, far above a momentary step-out");
        assertEquals(72_000, InfinityConfig.MAX_IDLE_FORCED_CHUNK_RELEASE_TICKS);

        // The unit-test JVM has no config file, so the documented defaults must resolve.
        // Verified on the live server 2026-11-23: the release fires and the chunks unload, so it ships
        // enabled. (The "frozen counters" that first looked like a wedge were vanilla's
        // pause-when-empty-seconds=60 with nobody online.)
        assertTrue(InfinityConfig.releaseIdleForcedChunks());
        assertEquals(600, InfinityConfig.idleForcedChunkReleaseTicks());
    }

    @Test
    @DisplayName("the per-dimension state can be cleared (server stop / test isolation)")
    void theStateCanBeCleared() {
        IdleTicketReleaser.reset();
        assertEquals(0, IdleTicketReleaser.releasedTotal());
        // The other accessors must tolerate a null level instead of throwing in the command handler.
        assertEquals(0, IdleTicketReleaser.emptyTicks(null));
        assertFalse(IdleTicketReleaser.alreadyReleased(null));
    }
}
