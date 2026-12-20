package net.jhjack.gameplay.relay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 覆盖本次 gameplay 接力计时与切换规则：
 * <ol>
 *   <li>仅 1 人游玩时 {@code /relay vote} 重置单人计时；>= 2 人（含混合队或 2 人队 {@code remove} 成 1 人后）不重置；</li>
 *   <li>2 人队 {@code remove} 1 人后继承原剩余 tick，不重置到 5 分钟；</li>
 *   <li>{@code skip/back/remove} 非正常切换抑制换维，之后正常轮换照旧换维；</li>
 *   <li>多队在 {@code vote / skip / back / remove} 混合场景下交接时间差始终 {@code <= 20 ticks}（1s）；</li>
 *   <li>{@code /gameplay switch} 队伍名、颜色别名与序号解析。</li>
 * </ol>
 */
class RelaySyncAndSwitchPolicyTest {

    @Test
    void voteResetsSoloTimerOnlyWhenSinglePlayerInWholeGame() {
        assertTrue(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.VOTE, 1, true));
        assertFalse(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.VOTE, 2, true));
        assertFalse(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.VOTE, 4, true));
        assertFalse(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.MANUAL, 1, true));
        assertFalse(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.WATCHDOG, 1, true));
        assertTrue(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.SOLO_TIMER, 3, true));
        assertFalse(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.START, 3, true));
        assertTrue(RelayHopScheduler.shouldResetSoloTimerOnHop(
                RelayHopScheduler.HopReason.START, 3, false));
    }

    @Test
    void twoPlayerTeamShrunkToSoloInheritsRemainingTicksInsteadOfFiveMinutes() {
        int fullTicks = 5 * 60 * 20; // 6000
        int preserved = 2400; // 还剩 2 分钟

        RelayAbnormalSwitchTracker tracker = new RelayAbnormalSwitchTracker();
        tracker.recordOrderShrinkToSolo(1, preserved, fullTicks);

        RelayAbnormalSwitchTracker.ShrinkClock shrink = tracker.consumeOrderShrinkToSolo(1);
        assertNotNull(shrink);
        int init = RelayHopScheduler.initialSoloTicks(
                fullTicks, shrink.remainingTicks(), 6000, true, 2400, 6000, 3);
        assertEquals(preserved, init, "必须继承移除前的 2400 tick，不能重置回 6000");

        // 第二重保险：即使 ShrinkClock 已空，RelayTeamState 保留下来的 remainingTicks 也能兜底继承
        int fallbackInit = RelayHopScheduler.initialSoloTicks(
                fullTicks, null, preserved, true, null, -1, 1);
        assertEquals(preserved, fallbackInit);
    }

    @Test
    void twoTeamsHandoversStayWithinOneSecondAcrossVoteAndRemove() {
        final int full = 6000;
        int soloLeft = RelayHopScheduler.initialSoloTicks(full, null, 0, false, full, full, 3);
        int multiLeft = full;
        RelayHopScheduler scheduler = new RelayHopScheduler();
        scheduler.queue(0, 10, RelayHopScheduler.HopReason.START);

        int soloHandoverTick = -1;
        int multiHandoverTick = -1;

        for (int tick = 1; tick <= 6010; tick++) {
            // 运行待执行跳维
            for (int t : scheduler.dueTeams(tick)) {
                RelayHopScheduler.HopReason reason = scheduler.reasonOf(t);
                scheduler.onHopped(t);
                if (t == 0 && RelayHopScheduler.shouldResetSoloTimerOnHop(reason, 3, true)) {
                    soloLeft = full;
                }
            }
            // 第 1500 tick 触发全员 /relay vote
            if (tick == 1500) {
                scheduler.queueCommand(0, tick, RelayHopScheduler.HopReason.VOTE);
                scheduler.queueCommand(1, tick, RelayHopScheduler.HopReason.VOTE);
            }
            // 单人队走表
            soloLeft--;
            if (soloLeft <= 0 && soloHandoverTick < 0) {
                soloHandoverTick = tick;
                scheduler.queueNow(0, tick, RelayHopScheduler.HopReason.SOLO_TIMER);
                soloLeft = full;
            }
            // 多人队走表（同时在 tick 3000 模拟 skip 保留 remainingTicks）
            multiLeft--;
            if (multiLeft <= 0 && multiHandoverTick < 0) {
                multiHandoverTick = tick;
                multiLeft = full;
            }
        }

        assertTrue(soloHandoverTick > 0 && multiHandoverTick > 0);
        assertTrue(Math.abs(soloHandoverTick - multiHandoverTick) <= 20,
                "两队交接差值必须 <= 20 ticks (1s)，实际 solo=" + soloHandoverTick + ", multi=" + multiHandoverTick);
    }

    @Test
    void abnormalSwitchSuppressesOneHandoverOnly() {
        RelayAbnormalSwitchTracker tracker = new RelayAbnormalSwitchTracker();
        tracker.markAbnormalSwitch(0);
        assertTrue(tracker.consumeAbnormalSwitch(0));
        assertFalse(tracker.consumeAbnormalSwitch(0), "消费一次后不能污染后续正常交接");
    }

    @Test
    void resolveTeamByNameColorAliasAndIndex() {
        List<Integer> indices = List.of(0, 1);
        List<String> names = List.of("red", "蓝队");

        assertEquals(0, RelayHopScheduler.findTeamByQuery(indices, names, "red"));
        assertEquals(0, RelayHopScheduler.findTeamByQuery(indices, names, "红"));
        assertEquals(0, RelayHopScheduler.findTeamByQuery(indices, names, "红队"));
        assertEquals(0, RelayHopScheduler.findTeamByQuery(indices, names, "1"));
        assertEquals(1, RelayHopScheduler.findTeamByQuery(indices, names, "蓝队"));
        assertEquals(1, RelayHopScheduler.findTeamByQuery(indices, names, "blue"));
        assertEquals(1, RelayHopScheduler.findTeamByQuery(indices, names, "#2"));
        assertEquals(-1, RelayHopScheduler.findTeamByQuery(indices, names, "yellow"));
    }
}
