package net.jhjack.gameplay.relay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class SoloClockStepTest {
    @Test void partialSecondsNeverDisplayZeroBeforeExpiry() {
        for (int ticks = 1; ticks <= 20; ticks++) assertEquals(1, SoloClockStep.secondsLeft(ticks));
        assertEquals(0, SoloClockStep.secondsLeft(0));
        assertEquals(2, SoloClockStep.secondsLeft(21));
    }
    @Test void activeTurnTicksOnlyWithOnlineRunnerAndNoGlobalWait() {
        assertEquals(SoloClockStep.ADVANCE, SoloClockStep.decide(1, true, "RUNNING", false, true));
        assertEquals(SoloClockStep.HOLD, SoloClockStep.decide(1, true, "RUNNING", false, false));
        assertEquals(SoloClockStep.HOLD, SoloClockStep.decide(1, true, "RUNNING", true, true));
    }
    @Test void pausePrestartAndReconnectDoNotResetOrConsumeRemainingTime() {
        for (String phase : new String[]{"COUNTDOWN", "PAUSED", "WAITING"}) {
            for (boolean online : new boolean[]{false, true}) {
                assertEquals(SoloClockStep.HOLD, SoloClockStep.decide(1, true, phase, false, online));
            }
        }
    }
    @Test void removedTeamMultiplayerAndFinishedTurnClearTheirTimers() {
        assertEquals(SoloClockStep.CLEAR, SoloClockStep.decide(0, true, "RUNNING", false, false));
        assertEquals(SoloClockStep.CLEAR, SoloClockStep.decide(2, true, "RUNNING", false, true));
        assertEquals(SoloClockStep.CLEAR, SoloClockStep.decide(1, false, "FINISHED", false, true));
    }
}
