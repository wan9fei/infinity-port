package net.jhjack.gameplay.relay;

import java.util.ArrayList;
import java.util.List;
import net.jhjack.gameplay.relay.RelayHopScheduler.Destination;
import net.jhjack.gameplay.relay.RelayHopScheduler.HopReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RelayWarmupTest {
    @Test void forecastsUseTheRealClockOfEachTeamWithoutQueueingATransfer() {
        assertFalse(RelayHopScheduler.forecast(2, 1201, 1, 0, true));
        assertTrue(RelayHopScheduler.forecast(2, 1200, 0, 0, true));
        assertTrue(RelayHopScheduler.forecast(2, 100, 0, 0, false));
        assertFalse(RelayHopScheduler.forecast(1, 20, 1201, 0, true));
        assertTrue(RelayHopScheduler.forecast(1, 5000, 1200, 0, false));
        assertTrue(RelayHopScheduler.forecast(1, 500, 100, 0, false));
        assertFalse(RelayHopScheduler.forecast(1, 500, 0, 0, true));
        assertFalse(RelayHopScheduler.forecast(2, 0, 1, 0, true));
        assertFalse(RelayHopScheduler.forecast(2, 0, 0, 6, true));
        assertTrue(RelayHopScheduler.forecast(2, 0, 0, 5, true));
        assertFalse(RelayHopScheduler.forecast(2, 0, 0, 5, false));
    }

    @Test void oneMinuteForecastNeverMovesTheDeadlineOfANaturalOrExplicitHop() {
        assertFalse(RelayHopScheduler.preparePending(HopReason.HANDOVER, 1201));
        assertTrue(RelayHopScheduler.preparePending(HopReason.HANDOVER, 1200));
        assertTrue(RelayHopScheduler.preparePending(HopReason.SOLO_TIMER, 0));
        assertFalse(RelayHopScheduler.preparePending(HopReason.WATCHDOG, 0));
        assertFalse(RelayHopScheduler.preparePending(HopReason.MANUAL, 0));
        for (var command : List.of(HopReason.SWITCH, HopReason.VOTE)) {
            var queue = new RelayHopScheduler();
            assertFalse(RelayHopScheduler.preparePending(command, 101));
            assertTrue(RelayHopScheduler.preparePending(command, 100));
            assertTrue(queue.queueCommand(0, 44, command));
            queue.queueNow(0, 75, HopReason.SOLO_TIMER);
            assertTrue(queue.dueTeams(143).isEmpty());
            assertEquals(List.of(0), queue.dueTeams(144));
        }
    }

    @Test void warmupHeartbeatsContinueThroughForecastAndWaitWithoutChangingIds() {
        var warmups = new RelayWarmups();
        assertFalse(warmups.requestDue(1, 10, true));
        warmups.reserve(1, 42);
        for (int elapsed = 0; elapsed <= 1800; elapsed++) {
            assertEquals(elapsed % 100 == 0, warmups.requestDue(1, 10 + elapsed, false));
            assertEquals(42, warmups.id(1));
        }
        assertTrue(warmups.requestDue(1, 1815, true));
        assertFalse(warmups.requestDue(1, 1815, false));
        assertFalse(warmups.requestDue(1, 1815, true));
        assertFalse(warmups.requestDue(1, 1914, false));
        assertTrue(warmups.requestDue(1, 1915, false));
        warmups.release(1, id -> assertEquals(42, id));
        warmups.reserve(1, 24);
        assertTrue(warmups.requestDue(1, 1915, false));
    }

    @Test void waitingIsTeamLocalAndDoesNotPauseTheDestinationTimeout() {
        var warmups = new RelayWarmups();
        var queue = new RelayHopScheduler();
        queue.queueCommand(0, 10, HopReason.SWITCH);
        assertFalse(warmups.waitingChanged(0, true));
        warmups.reserve(0, 44);
        warmups.reserve(1, 45);
        for (int t = 110; t < 710; t++) {
            assertEquals(Destination.WAIT, RelayHopScheduler.destination(queue.remaining(0, t), false, false));
            assertEquals(t == 110, warmups.waitingChanged(0, true));
            assertEquals(SoloClockStep.HOLD, SoloClockStep.decide(1, true, "RUNNING", warmups.isWaiting(0), true));
            assertEquals(SoloClockStep.ADVANCE, SoloClockStep.decide(1, true, "RUNNING", warmups.isWaiting(1), true));
        }
        assertEquals(Destination.TIMEOUT, RelayHopScheduler.destination(queue.remaining(0, 710), false, false));
        assertTrue(warmups.waitingChanged(0, false));
        assertFalse(warmups.waitingChanged(0, false));
        assertEquals(SoloClockStep.ADVANCE, SoloClockStep.decide(1, true, "RUNNING", warmups.isWaiting(0), true));
    }

    @Test void releaseClearsTheOldWaitBeforeTeamIndexReuseEvenOnTicketFailure() {
        var warmups = new RelayWarmups();
        warmups.reserve(0, 54);
        assertTrue(warmups.waitingChanged(0, true));
        assertTrue(warmups.displayChanged(0, -1));
        assertThrows(IllegalStateException.class, () -> warmups.release(0, id -> {
            throw new IllegalStateException("ticket already removed");
        }));
        assertFalse(warmups.isWaiting(0));
        assertNull(warmups.id(0));
        warmups.reserve(0, 45);
        assertTrue(warmups.displayChanged(0, -1));
        assertTrue(warmups.waitingChanged(0, true));
    }

    @Test void switchOverlappingALateHandoverClearsTheWaitAndKeepsItsReservedDestination() {
        var warmups = new RelayWarmups();
        var queue = new RelayHopScheduler();
        queue.queue(0, 100, HopReason.HANDOVER);
        warmups.reserve(0, 42);
        assertTrue(warmups.waitingChanged(0, true));
        assertTrue(queue.queueCommand(0, 111, HopReason.SWITCH));
        assertTrue(warmups.waitingChanged(0, false));
        assertEquals(42, warmups.id(0));
        assertFalse(queue.queueCommand(0, 116, HopReason.VOTE));
        assertEquals(211, queue.nextDueTick());
        assertEquals(Destination.WAIT, RelayHopScheduler.destination(queue.remaining(0, 210), true, false));
        assertEquals(Destination.READY, RelayHopScheduler.destination(queue.remaining(0, 211), true, false));
    }

    @Test void automaticSwitchSettingsDoNotDisableVotesOrCommands() {
        assertTrue(RelayHopScheduler.disabled(HopReason.START, false, true, 2));
        assertTrue(RelayHopScheduler.disabled(HopReason.SOLO_TIMER, true, false, 1));
        assertTrue(RelayHopScheduler.disabled(HopReason.SOLO_TIMER, true, true, 2));
        assertFalse(RelayHopScheduler.disabled(HopReason.SOLO_TIMER, false, true, 1));
        for (var reason : List.of(HopReason.SWITCH, HopReason.VOTE, HopReason.WATCHDOG, HopReason.MANUAL)) {
            assertFalse(RelayHopScheduler.disabled(reason, false, false, 2));
        }
    }

    @Test void voteStartsThreeTeamsTogetherAndDoesNotMoveEarlyEvenWhenReady() {
        var queue = new RelayHopScheduler();
        for (int team = 0; team < 3; team++) assertTrue(queue.queueCommand(team, 41, HopReason.VOTE));
        for (int tick = 41; tick < 141; tick++) {
            assertTrue(queue.dueTeams(tick).isEmpty());
            assertEquals(Destination.WAIT, RelayHopScheduler.destination(queue.remaining(0, tick), true, false));
        }
        assertEquals(List.of(0, 1, 2), queue.dueTeams(141));
        assertEquals(Destination.READY, RelayHopScheduler.destination(queue.remaining(0, 141), true, false));
    }

    @Test void commandCanReplaceAnOlderHandoverButNoHandoverCanShortenTheFiveSeconds() {
        for (var reason : List.of(HopReason.SWITCH, HopReason.VOTE)) {
            var queue = new RelayHopScheduler();
            queue.queue(0, 10, HopReason.START);
            assertTrue(queue.queueCommand(0, 4, reason));
            assertFalse(queue.queueCommand(0, 50, reason));
            queue.queue(0, 26, HopReason.HANDOVER);
            queue.queueNow(0, 88, HopReason.SOLO_TIMER);
            assertEquals(reason, queue.reasonOf(0));
            assertEquals(104, queue.nextDueTick());
            assertEquals(List.of(0), queue.dueTeams(104));
            queue.onHopped(0);
            assertTrue(queue.dueTeams(200).isEmpty());
        }
    }

    @Test void countdownStopsForWaitingTeamsOnly() {
        var queue = new RelayHopScheduler();
        queue.queueCommand(0, 3, HopReason.SWITCH);
        queue.queueCommand(1, 3, HopReason.SWITCH);
        for (int i = 0; i < 42; i++) queue.pause(1, i + 4);
        assertEquals(List.of(0), queue.dueTeams(103));
        assertEquals(42, queue.remaining(1, 103));
        queue.onHopped(0);
        assertEquals(List.of(1), queue.dueTeams(145));
        queue.clear();
        assertTrue(queue.isEmpty());
    }

    @Test void disconnectDuringChunkWaitDoesNotReplayTheCountdownOrResetTheTimeout() {
        var queue = new RelayHopScheduler();
        queue.queueCommand(0, 0, HopReason.SWITCH);
        assertEquals(List.of(0), queue.dueTeams(130));
        for (int tick = 131; tick <= 200; tick++) {
            queue.pause(0, tick);
            assertTrue(queue.dueTeams(tick).isEmpty());
            assertEquals(-30, queue.remaining(0, tick));
        }
        assertEquals(List.of(0), queue.dueTeams(201));
        assertEquals(-31, queue.remaining(0, 201));
    }

    @Test void emergencyAndExplicitHopStillBypassWarmup() {
        for (var immediate : List.of(HopReason.MANUAL, HopReason.WATCHDOG)) {
            var queue = new RelayHopScheduler();
            queue.queueCommand(1, 0, HopReason.SWITCH);
            queue.queueNow(1, 10, immediate);
            queue.queueNow(1, 10, HopReason.SOLO_TIMER);
            assertEquals(immediate, queue.reasonOf(1));
            assertFalse(queue.queueCommand(1, 10, HopReason.VOTE));
            assertEquals(List.of(1), queue.dueTeams(10));
        }
    }

    @Test void waitingForChunksNeverTurnsIntoASynchronousTeleport() {
        assertEquals(Destination.WAIT, RelayHopScheduler.destination(0, false, false));
        assertEquals(Destination.WAIT, RelayHopScheduler.destination(-599, false, false));
        assertEquals(Destination.READY, RelayHopScheduler.destination(-599, true, false));
        assertEquals(Destination.TIMEOUT, RelayHopScheduler.destination(-600, false, false));
        assertEquals(Destination.FAILED, RelayHopScheduler.destination(0, false, true));
    }

    @Test void reservationCannotBeSharedOrReplacedAndIsReleasedExactlyOnce() {
        var warmups = new RelayWarmups();
        warmups.reserve(0, 12);
        warmups.reserve(1, 13);
        assertThrows(IllegalArgumentException.class, () -> warmups.reserve(0, 99));
        assertThrows(IllegalArgumentException.class, () -> warmups.reserve(2, 12));
        var cancelled = new ArrayList<Integer>();
        warmups.release(0, cancelled::add);
        warmups.release(0, cancelled::add);
        assertEquals(List.of(12), cancelled);
        assertNull(warmups.id(0));
        assertEquals(13, warmups.id(1));
        assertEquals(List.of(13), new ArrayList<>(warmups.destinations()));
    }

    @Test void countdownHasOneCuePerSecondAndOneClearAfterLoading() {
        var warmups = new RelayWarmups();
        var shown = new ArrayList<Integer>();
        for (int left = 100; left >= 1; left--) {
            int seconds = SoloClockStep.secondsLeft(left);
            if (warmups.displayChanged(0, seconds)) shown.add(seconds);
        }
        assertEquals(List.of(5, 4, 3, 2, 1), shown);
        assertTrue(warmups.displayChanged(0, -1));
        assertFalse(warmups.displayChanged(0, -1));
        assertTrue(warmups.displayChanged(0, 0));
        assertFalse(warmups.displayChanged(0, 0));
    }
}
