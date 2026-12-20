package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.jhjack.gameplay.GameplayConfig;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bingo 目标判定节流（gameplay 0.9.13，按服务器 tick）。
 *
 * <p>回归守卫：线上 45 秒 JFR 里 {@code ScoredItemCheck#tickCard}（每 tick 展开所有玩家背包）
 * 占 Server thread 采样的 67%。第一版按毫秒（50 ms）节流在 20 TPS 下完全无效，
 * 这里同时钉住 tick 语义。
 */
class BingoObjectiveThrottleTest {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay-test");

    @Test
    void intervalZeroDisablesTheThrottle() {
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(1000L, 999L, 0), "0 = 不节流");
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(5L, 5L, 0));
    }

    @Test
    void firstCallAlwaysRuns() {
        // lastRunTick == NEVER 表示还没跑过 → 一定执行
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(123L,
                Long.MIN_VALUE, 3));
    }

    @Test
    void withinTheIntervalIsSkippedAndAfterItRuns() {
        long last = 100L;
        assertTrue(BingoObjectiveThrottle.shouldSkipAt(last, last, 3), "同一 tick → 跳过");
        assertTrue(BingoObjectiveThrottle.shouldSkipAt(last + 1, last, 3), "+1 tick → 跳过");
        assertTrue(BingoObjectiveThrottle.shouldSkipAt(last + 2, last, 3), "+2 tick → 跳过");
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(last + 3, last, 3), "+3 tick → 放行");
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(last + 300, last, 3), "远超 → 放行");
    }

    @Test
    void tickGoingBackwardsDoesNotLockTheThrottle() {
        // 计数回退（重启复用静态状态）时宁可放行，也不要把判定永久卡死
        assertFalse(BingoObjectiveThrottle.shouldSkipAt(10L, 1_000_000L, 3));
    }

    @Test
    void statefulShouldSkipCountsAndResets() {
        UUID id = UUID.randomUUID();
        BingoObjectiveThrottle.reset();
        for (int i = 0; i < 5; i++) {
            BingoObjectiveThrottle.onServerTick();
        }
        assertFalse(BingoObjectiveThrottle.shouldSkip(id), "第一次必须放行");
        assertTrue(BingoObjectiveThrottle.shouldSkip(id), "同 tick 第二次必须被节流");
        assertTrue(BingoObjectiveThrottle.shouldSkip(id), "同 tick 第三次必须被节流");
        assertEquals(1, BingoObjectiveThrottle.ranCount());
        assertEquals(2, BingoObjectiveThrottle.skippedCount());
        String text = BingoObjectiveThrottle.describe();
        assertTrue(text.contains("ran=1") && text.contains("skipped=2"), text);

        BingoObjectiveThrottle.reset();
        assertEquals(0, BingoObjectiveThrottle.ranCount());
        assertFalse(BingoObjectiveThrottle.shouldSkip(id), "reset 之后重新放行");
    }

    @Test
    void allCardsScoreEvenWithFixedOrderingAndAcrossPruning() {
        BingoObjectiveThrottle.reset();
        UUID[] cards = { UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID() };
        for (int tick = 0; tick < 210; tick++) {
            BingoObjectiveThrottle.onServerTick();
            for (UUID card : cards) {
                assertEquals(tick % 3 != 0, BingoObjectiveThrottle.shouldSkip(card));
            }
        }
        assertEquals(280, BingoObjectiveThrottle.ranCount());
        assertEquals(560, BingoObjectiveThrottle.skippedCount());
        assertFalse(BingoObjectiveThrottle.shouldSkip(UUID.randomUUID()), "新卡立即判定");
    }

    @Test
    void configDefaultIsSaneAndClamped() {
        GameplayConfig config = new GameplayConfig();
        assertEquals(3, config.bingo.objectiveTickIntervalTicks, "默认 3 tick");
        assertEquals(3, GameplayConfig.DEFAULT_OBJECTIVE_TICK_INTERVAL_TICKS);
        assertEquals(20, GameplayConfig.MAX_OBJECTIVE_TICK_INTERVAL_TICKS);

        config.bingo.objectiveTickIntervalTicks = -1;
        config.sanitize(LOG);
        assertEquals(0, config.bingo.objectiveTickIntervalTicks, "负数钳到 0（关闭节流）");

        config.bingo.objectiveTickIntervalTicks = 99;
        config.sanitize(LOG);
        assertEquals(GameplayConfig.MAX_OBJECTIVE_TICK_INTERVAL_TICKS,
                config.bingo.objectiveTickIntervalTicks, "过大钳到上限");
    }

    @Test
    void intervalFallsBackToTheDefaultWithoutAServer() {
        // 没有服务器/配置时也必须给出可用值（mixin 不能因为拿不到配置就崩）
        assertEquals(GameplayConfig.DEFAULT_OBJECTIVE_TICK_INTERVAL_TICKS,
                BingoObjectiveThrottle.intervalTicks(), "配置不可用时退回默认 3 tick");
    }
}
