package net.jhjack.gameplay.relay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link RelayHopScheduler} 的纯逻辑单测（不依赖 Minecraft / relay-survival / 真实服务器）。
 *
 * <p>覆盖 0.9.18「/relay skip 后有概率未传维」修复的四种时序：
 * <ol>
 *   <li>距上次跳维 &lt; 30 秒的交接（模拟手动 {@code /relay skip}）仍然排队并执行跳维；</li>
 *   <li>正常 5 分钟计时交接不受影响（Bingo 下 10 tick 延迟照旧）；</li>
 *   <li>watchdog 隔离的立即跳维不被别的队伍的延迟/节流拖住；</li>
 *   <li>排队期间接力者短暂缺失不会永久丢跳维（保留并重试）。</li>
 * </ol>
 *
 * <p>说明：真正的传送（{@code RelayHop.hopTeam}）需要服务器世界，不在单测范围；
 * 单测断言的是「到期 tick + 队列生命周期」：交接事件一定被排进队列、在正确 tick 到期、
 * 执行成功后整条任务才算完成，不会出现 {@code lastRunner} 已更新但队列里没有任务的情况。
 */
class RelayHopSchedulerTest {

    private static final int HOP_DELAY_TICKS = 10;
    private static final int MIN_INTERVAL_SECONDS = 30;
    private static final int MIN_INTERVAL_TICKS = MIN_INTERVAL_SECONDS * 20;

    // ------------------------------------------------------------------------------------
    // 1) /relay skip（距上次跳维 < 30s）仍然会排队并执行跳维
    // ------------------------------------------------------------------------------------

    @Test
    void bingoDisablesThrottleSoSkipWithinThirtySecondsStillHops() {
        // Bingo 是默认接管模式：hopMinIntervalSeconds 必须被忽略（0 tick 节流）。
        assertEquals(0, RelayHopScheduler.minIntervalTicks(MIN_INTERVAL_SECONDS, true));
        assertFalse(RelayHopScheduler.throttleEnabled(MIN_INTERVAL_SECONDS, true));

        RelayHopScheduler queue = new RelayHopScheduler();
        int lastHopTick = 100;
        int skipTick = 120;   // 距上次跳维 20 tick = 1 秒，远小于 30 秒 → 0.9.11 会在这里丢弃
        int due = RelayHopScheduler.handoverDueTick(
                skipTick, HOP_DELAY_TICKS, lastHopTick, 0, false, true);
        assertEquals(skipTick + HOP_DELAY_TICKS, due, "Bingo 下交接仍按 hopDelayTicks 立即排队");

        queue.queue(0, due);
        assertTrue(queue.dueTeams(due - 1).isEmpty(), "延迟未到不应执行");
        assertEquals(List.of(0), queue.dueTeams(due), "到点必须执行这次交接的跳维（不再永久漏掉）");
        queue.onHopped(0);
        assertTrue(queue.isEmpty());
    }

    @Test
    void bingoRepeatedSkipsEverySecondEachGetTheirOwnHop() {
        // 模拟 e2e：连续 /relay skip all，每 20 tick（1 秒）一次交接。
        RelayHopScheduler queue = new RelayHopScheduler();
        Integer lastHopTick = null;
        int handovers = 0;
        int hops = 0;
        for (int tick = 1; tick <= 400; tick++) {
            // 交接只到 380（390 是最后一次交接的到期 tick），保证循环结束前全部执行完。
            if (tick <= 380 && tick % 20 == 0) {
                int due = RelayHopScheduler.handoverDueTick(
                        tick, HOP_DELAY_TICKS, lastHopTick, 0, false, true);
                queue.queue(0, due);
                handovers++;
            }
            for (int teamIndex : queue.dueTeams(tick)) {
                queue.onHopped(teamIndex);
                lastHopTick = tick;
                hops++;
            }
        }
        // 交接 20..380 共 19 次；每次交接都在 +10 tick 处执行 → 19 次跳维，一次都不能少。
        assertEquals(19, handovers);
        assertEquals(handovers, hops, "Bingo 下每次交接都必须对应一次换维");
        assertTrue(queue.isEmpty(), "400 tick 后队列应已清空");
    }

    // ------------------------------------------------------------------------------------
    // 2) 正常 5 分钟计时交接不受影响；非 Bingo 节流只延后不丢弃
    // ------------------------------------------------------------------------------------

    @Test
    void normalFiveMinuteHandoverStillHopsAfterDelayOnly() {
        RelayHopScheduler queue = new RelayHopScheduler();
        int previousHop = 0;
        int normalEndTick = 5 * 60 * 20;   // 5 分钟 = 6000 tick
        int due = RelayHopScheduler.handoverDueTick(
                normalEndTick, HOP_DELAY_TICKS, previousHop, MIN_INTERVAL_TICKS, false, true);
        assertEquals(normalEndTick + HOP_DELAY_TICKS, due,
                "正常计时交接（间隔 5 分钟 > 30 秒）只受 hopDelayTicks 影响");
        queue.queue(0, due);
        assertTrue(queue.dueTeams(due - 1).isEmpty());
        assertEquals(List.of(0), queue.dueTeams(due));
    }

    @Test
    void nonBingoThrottleDefersInsteadOfDropping() {
        // 非 Bingo 模式保留 30 秒节流，但 0.9.11 的 continue 丢弃改成「延后到 lastHop+30s」。
        assertEquals(MIN_INTERVAL_TICKS, RelayHopScheduler.minIntervalTicks(MIN_INTERVAL_SECONDS, false));
        assertTrue(RelayHopScheduler.throttleEnabled(MIN_INTERVAL_SECONDS, false));

        RelayHopScheduler queue = new RelayHopScheduler();
        int lastHopTick = 100;
        int skipTick = 200;   // 距上次跳维 5 秒 < 30 秒
        int due = RelayHopScheduler.handoverDueTick(
                skipTick, HOP_DELAY_TICKS, lastHopTick, MIN_INTERVAL_TICKS, false, true);
        assertEquals(lastHopTick + MIN_INTERVAL_TICKS, due, "节流命中的交接延后到 lastHop+30s");

        queue.queue(0, due);
        assertFalse(queue.isEmpty(), "节流命中的交接必须留在队列里（0.9.17 之前是直接 continue 丢弃）");
        assertEquals(due, queue.nextDueTick());
        assertTrue(queue.dueTeams(due - 1).isEmpty(), "未到间隔下限不应执行");
        assertEquals(List.of(0), queue.dueTeams(due), "即使期间没有新交接，到点也必须执行（不会永久漏掉）");
        queue.onHopped(0);
        assertTrue(queue.isEmpty());
    }

    @Test
    void nonBingoSpamHandoversEventuallyDrainWithoutPermanentLoss() {
        // 非 Bingo 连续交接：节流把多次交接合并成「每 30 秒一跳」，但绝不能有交接永久丢失。
        RelayHopScheduler queue = new RelayHopScheduler();
        Integer lastHopTick = null;
        int hops = 0;
        for (int tick = 1; tick <= 2000; tick++) {
            if (tick <= 1240 && tick % 20 == 0) {
                int due = RelayHopScheduler.handoverDueTick(
                        tick, HOP_DELAY_TICKS, lastHopTick, MIN_INTERVAL_TICKS, false, true);
                queue.queue(0, due);
            }
            for (int teamIndex : queue.dueTeams(tick)) {
                queue.onHopped(teamIndex);
                lastHopTick = tick;
                hops++;
            }
        }
        // 节流下跳维 tick 固定为 30 / 630 / 1230 / 1830：4 次，且最后一次交接之后能排空。
        assertEquals(4, hops, "节流下仍应执行跳维（30/630/1230/1830），实际 " + hops);
        assertTrue(queue.isEmpty(), "最后一次交接之后队列必须能排空（不存在永久漏跳）");
    }

    @Test
    void firstRunnerRespectsHopOnStart() {
        // hopOnStart=true：首个接力者在 hopDelayTicks 后换维。
        assertEquals(HOP_DELAY_TICKS, RelayHopScheduler.handoverDueTick(
                0, HOP_DELAY_TICKS, null, MIN_INTERVAL_TICKS, true, true));
        // hopOnStart=false：首个接力者按用户配置不换维（这是配置语义，不是丢事件）。
        assertEquals(-1, RelayHopScheduler.handoverDueTick(
                0, HOP_DELAY_TICKS, null, MIN_INTERVAL_TICKS, true, false));
        // 但第二次交接（first=false）仍会排队。
        assertEquals(MIN_INTERVAL_TICKS, RelayHopScheduler.handoverDueTick(
                20, HOP_DELAY_TICKS, 0, MIN_INTERVAL_TICKS, false, false));
    }

    // ------------------------------------------------------------------------------------
    // 3) watchdog 隔离立即跳维不受影响
    // ------------------------------------------------------------------------------------

    @Test
    void watchdogImmediateHopIsNotBlockedByDeferredHandover() {
        RelayHopScheduler queue = new RelayHopScheduler();
        // 队伍 0 的交接命中 30 秒节流 → 延后到 tick 700。
        int deferredDue = RelayHopScheduler.handoverDueTick(
                200, HOP_DELAY_TICKS, 100, MIN_INTERVAL_TICKS, false, true);
        queue.queue(0, deferredDue);
        // 队伍 1 在 tick 500 被 watchdog 隔离 → 立即跳维（不等待接力轮换）。
        queue.queueNow(1, 500);
        // 同一 tick 内：watchdog 队伍立刻可执行，延后中的队伍不受影响。
        assertEquals(List.of(1), queue.dueTeams(500), "watchdog 必须立即执行，不被别的队伍拖住");
        assertTrue(queue.contains(0), "被节流延后的队伍仍在队列里");
        assertEquals(500, queue.nextDueTick(), "watchdog 队伍的到期 tick 最靠前（立即）");
        queue.onHopped(1);
        assertEquals(deferredDue, queue.nextDueTick(), "移走 watchdog 队伍后仍有延后的交接排队");
        assertEquals(List.of(0), queue.dueTeams(700), "延后的交接到点后仍会执行");
        queue.onHopped(0);
        assertTrue(queue.isEmpty());
    }

    @Test
    void watchdogHopBypassesMinimumInterval() {
        // watchdog 触发时不看 30 秒节流：queueNow 的到期 tick 就是当前 tick。
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queueNow(0, 500);
        assertEquals(List.of(0), queue.dueTeams(500));
    }

    // ------------------------------------------------------------------------------------
    // 4) pending 期间接力者短暂缺失不会永久丢跳维
    // ------------------------------------------------------------------------------------

    @Test
    void missingRunnerKeepsPendingHopAndRetriesUntilRunnerBack() {
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(0, 100);
        assertEquals(List.of(0), queue.dueTeams(100), "到期");

        // 到期时 relay 正在 COUNTDOWN/WAITING，接力者暂时不在线 → 不传送、不丢弃。
        int retryDue = queue.onRunnerMissing(0, 100);
        assertEquals(100 + RelayHopScheduler.MISSING_RUNNER_RETRY_TICKS, retryDue);
        assertTrue(queue.contains(0), "缺接力者时任务必须保留（0.9.17 之前直接丢）");
        assertTrue(queue.dueTeams(110).isEmpty(), "重试 tick 之前不重复执行");
        assertEquals(retryDue, queue.nextDueTick());
        assertTrue(queue.markMissingRunnerLogged(0), "首次缺接力者打 info 日志");
        assertFalse(queue.markMissingRunnerLogged(0), "之后打 debug，避免每 20 tick 刷屏");

        // 接力者回来：到重试 tick 立刻执行。
        assertEquals(List.of(0), queue.dueTeams(retryDue));
        queue.onHopped(0);
        assertTrue(queue.isEmpty());
    }

    @Test
    void canExecuteNowRequiresRunnerAndNoWaitingPhase() {
        assertTrue(RelayHopScheduler.canExecuteNow(true, false), "有在线接力者且不在等待期 → 可以跳");
        assertFalse(RelayHopScheduler.canExecuteNow(false, false), "没有在线接力者 → 先缓一缓");
        assertFalse(RelayHopScheduler.canExecuteNow(true, true), "relay 等待冻结期 → 先缓一缓");
        assertFalse(RelayHopScheduler.canExecuteNow(false, true));
    }

    @Test
    void missingRunnerRetryThenHopWorksAcrossTicks() {
        // 完整 tick 序列：排队 100 → 到期 100 缺 runner → 120 仍缺 → 140 恢复 → 跳维成功。
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(0, 100);
        int hops = 0;
        for (int tick = 100; tick <= 160; tick++) {
            boolean runnerOnline = tick >= 140;
            for (int teamIndex : queue.dueTeams(tick)) {
                if (!RelayHopScheduler.canExecuteNow(runnerOnline, false)) {
                    queue.onRunnerMissing(teamIndex, tick);
                } else {
                    queue.onHopped(teamIndex);
                    hops++;
                }
            }
        }
        assertEquals(1, hops, "接力者恢复后必须补上这次跳维");
        assertTrue(queue.isEmpty());
    }

    // ------------------------------------------------------------------------------------
    // 队列合并 / 清理
    // ------------------------------------------------------------------------------------

    @Test
    void sameTeamRapidHandoversKeepEarliestDueTick() {
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(0, 500);
        queue.queue(0, 400);
        assertEquals(400, queue.nextDueTick(), "同一队的多次交接合并到最早的到期 tick");
        queue.queue(0, 600);
        assertEquals(400, queue.nextDueTick());
        assertEquals(List.of(0), queue.dueTeams(400));
    }

    @Test
    void retainTeamsPrunesOnlyDisappearedTeams() {
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(0, 100);
        queue.queue(1, 200);
        queue.retainTeams(Set.of(1));
        assertFalse(queue.contains(0), "队伍消失后不保留跳维任务");
        assertTrue(queue.contains(1));
        assertEquals(200, queue.nextDueTick());
    }

    @Test
    void hopFailureRemovesEntryAndQueueStartsEmpty() {
        RelayHopScheduler queue = new RelayHopScheduler();
        assertTrue(queue.isEmpty());
        assertEquals(-1, queue.nextDueTick());
        queue.queue(0, 100);
        queue.onHopFailed(0);
        assertTrue(queue.isEmpty(), "跳维失败（Result==null）由调用方记 error 并清队列项，避免死循环重试");
    }

    @Test
    void describeShowsRemainingTicks() {
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(0, 130);
        queue.queue(1, 90);
        String text = queue.describe(50);
        assertTrue(text.contains("#1 HANDOVER 80 tick"), text);
        assertTrue(text.contains("#2 HANDOVER 40 tick"), text);
        assertTrue(text.contains("40 tick"), text);   // 90 - 50
        assertTrue(text.contains("80 tick"), text);   // 130 - 50
    }

    @Test
    void dueTeamsIncludesAllDueTeamsInTeamOrder() {
        RelayHopScheduler queue = new RelayHopScheduler();
        queue.queue(2, 100);
        queue.queue(0, 50);
        queue.queue(1, 100);
        List<Integer> due = new ArrayList<>(queue.dueTeams(100));
        assertEquals(List.of(0, 1, 2), due);
        assertEquals(List.of(0, 1, 2), queue.dueTeams(100), "查询不应移除队列项");
    }
}
