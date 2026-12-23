package net.jhjack.gameplay.relay;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SoloTurnClockTest {
    @Test void oneMinuteSettingBeatsFiveMinuteGameplayPresetAcrossRepeatedHops() {
        int relayTicks = 60 * 20;
        int first = RelayHopScheduler.initialSoloTicks(relayTicks, null, relayTicks, false, null, -1, 1);
        var clock = new SoloTurnClock(relayTicks, first);
        for (int round = 1; round <= 3; round++) {
            assertEquals(1200, clock.totalTicks);
            assertEquals("01:00", SoloClockStep.formatTime(SoloClockStep.secondsLeft(clock.remainingTicks())));
            assertTrue(RelayHopScheduler.forecast(1, 6000, clock.remainingTicks(), 0, true));
            for (int i = 1; i < 1200; i++) assertTrue(clock.advance() > 0);
            assertEquals(0, clock.advance());
            assertEquals(0, clock.advance(), "Waiting for the destination must not consume a new turn");
            int next = SoloTurnClock.nextTurnTicks(-1, 60, relayTicks, 300);
            clock = new SoloTurnClock(next, next);
        }
    }

    @Test void changedSettingsTakeEffectAfterTheCurrentTurn() {
        var clock = new SoloTurnClock(1200, 1200);
        for (int i = 0; i < 400; i++) clock.advance();
        int next = SoloTurnClock.nextTurnTicks(-1, 180, 1200, 300);
        assertEquals(3600, next, "The Relay snapshot still describes its first turn");
        assertEquals(1200, clock.totalTicks);
        assertEquals(800, clock.remainingTicks());
        assertFalse(RelayHopScheduler.forecast(1, 1200, next, 0, true));
    }

    @Test void perTeamOverrideAndCompatibilityFallbacksRespectTheirPriority() {
        assertEquals(600, SoloTurnClock.nextTurnTicks(30, 60, 1200, 300));
        assertEquals(1200, SoloTurnClock.nextTurnTicks(-1, 60, 6000, 300));
        assertEquals(1217, SoloTurnClock.nextTurnTicks(-1, -1, 1217, 300));
        assertEquals(6000, SoloTurnClock.nextTurnTicks(-1, -1, -1, 300));
    }
}
