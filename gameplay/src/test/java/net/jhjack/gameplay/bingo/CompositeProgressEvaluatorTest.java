package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CompositeProgressEvaluatorTest {

    @Test
    void countsPartialTeamProgressAndRequiresMinimumDistinctItems() {
        Instant t1 = Instant.parse("2026-12-05T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-05T10:01:00Z");
        Instant t3 = Instant.parse("2026-12-05T10:02:00Z");

        var partial = CompositeProgressPolicy.evaluateTeamProgress(3, 6, 6, List.of(t1, t2));
        assertEquals(2f / 3f, partial.progress(), 1e-5f);
        assertFalse(partial.satisfied());
        assertNull(partial.completionInstant());

        var done = CompositeProgressPolicy.evaluateTeamProgress(3, 6, 6, List.of(t3, t1, t2));
        assertEquals(1f, done.progress(), 1e-5f);
        assertTrue(done.satisfied());
        assertEquals(t3, done.completionInstant(), "Completion instant should be the 3rd achieved child timestamp");
    }
}
