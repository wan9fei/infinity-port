package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.gameplay.GameplayConfig;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * {@link GameStartRecipeUnlockPolicy} 的纯 JVM 单测（0.9.33）。
 *
 * <p>不加载任何 Minecraft 运行时类：只断言「观测到 inGame + 在线人数 + 配置」→「动作」的状态机，
 * 覆盖开局 transition、同局去重、零在线等待 JOIN、迟到补发、配置关闭、对局结束复位/抖动容忍、
 * reset 等路径。真实 {@code awardRecipes} 发包由 dev 服务器 e2e 覆盖。
 */
class GameStartRecipeUnlockPolicyTest {

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("gameplay-test");

    private static GameStartRecipeUnlockPolicy.Session session() {
        return new GameStartRecipeUnlockPolicy.Session();
    }

    // ------------------------------------------------------------------ 开局 transition / 去重

    @Test
    void idleSessionDoesNothingBeforeGameStarts() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase());
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(false, 5, true));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase());
        assertEquals(0, session.gameStartsObserved());
    }

    @Test
    void enteringGameWithOnlinePlayersAwardsOnce() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 2, true));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.NEED_START_AWARD, session.phase());

        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
        // 同一局后续 tick 不应重复发放。
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 2, true));
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 5, true));
        assertEquals(1, session.gameStartsObserved(), "只观测到一次开局");
    }

    @Test
    void startAwardFailureKeepsPendingForRetry() {
        // 发放失败时调用方不调 markStartAwarded：下一 tick 仍返回 AWARD_START_BATCH。
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 1, true));
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 1, true), "未 mark 前应继续待发放");
    }

    // ------------------------------------------------------------------ 零在线：等待 JOIN 补发

    @Test
    void zeroOnlineWaitsForPlayersThenJoinAwardsStartBatch() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.WAIT_FOR_PLAYERS,
                session.tick(true, 0, true));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.NEED_START_AWARD, session.phase());
        assertTrue(session.startAwardPending());
        // 仍无人在线：继续等待，不发放。
        assertEquals(GameStartRecipeUnlockPolicy.Action.WAIT_FOR_PLAYERS,
                session.tick(true, 0, true));
        assertEquals(GameStartRecipeUnlockPolicy.Action.WAIT_FOR_PLAYERS,
                session.tick(true, -3, true), "负数在线人数按 0 处理");

        // 第一个玩家 JOIN → 这一批算开局批次（对当前所有在线玩家发放）。
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.join(true, true, true));
        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
        // 之后的迟到玩家走单车补发。
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_LATE_JOIN,
                session.join(true, true, true));
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 2, true));
    }

    @Test
    void joinBeforeFirstTickAlsoOpensSessionAndAwardsBirdBatch() {
        // 服务器恢复现场时 Bingo 已经在开局状态：JOIN 早于第一次 tick 检测也应发开局批次。
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.join(true, true, true));
        assertEquals(1, session.gameStartsObserved());
        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
    }

    // ------------------------------------------------------------------ 迟到补发配置

    @Test
    void lateJoinAwardsPlayerWhenFlightBatchAlreadyDone() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 2, true);
        session.markStartAwarded();

        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_LATE_JOIN,
                session.join(true, true, true));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase(),
                "迟到补发不改变本局阶段");
    }

    @Test
    void lateJoinDisabledDoesNotAward() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 2, true);
        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.join(true, true, false));
    }

    @Test
    void joinOutsideGameDoesNothing() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.join(false, true, true));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase());
        assertEquals(0, session.gameStartsObserved());
        // 大厅里等的玩家不会提前解锁；开局 tick 时作为在线玩家被批量覆盖。
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 1, true));
    }

    @Test
    void startAwardDisabledSkipsBatchButLateJoinStillWorks() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 3, false));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase(),
                "开局发放关闭时本局直接进入 STARTED");
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_LATE_JOIN,
                session.join(true, false, true), "迟到补发独立于开局发放开关");
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.join(true, false, false));
    }

    @Test
    void bothSwitchesOffNeverAwards() {
        GameStartRecipeUnlockPolicy.Session session = session();
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 4, false));
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.join(true, false, false));
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.join(true, false, false));
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
    }

    // ------------------------------------------------------------------ 对局结束 / 抖动 / reset

    @Test
    void singleFalseObservationDoesNotEndSession() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 2, true);
        session.markStartAwarded();
        assertEquals(0, session.outOfGameChecks(), "游戏内不做离场计数");

        // 一次读不到（状态抖动）不清状态；随后又 true，同局不重复发。
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(false, 0, true));
        assertEquals(1, session.outOfGameChecks());
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE, session.tick(true, 2, true));
        assertEquals(0, session.outOfGameChecks(), "回到游戏内清零抖动计数");
    }

    @Test
    void continuousOutOfGameEndsSessionAndNextGameAwardsAgain() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 2, true);
        session.markStartAwarded();

        session.tick(false, 0, true);
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());
        session.tick(false, 0, true);
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase(),
                "连续 " + GameStartRecipeUnlockPolicy.END_DEBOUNCE_CHECKS + " 次 false 后复位");

        // 下一局开局重新发放。
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 2, true));
        assertEquals(2, session.gameStartsObserved());
    }

    @Test
    void resetReturnsToIdleAndAllowsRearm() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 2, true);
        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.STARTED, session.phase());

        session.reset();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase());
        assertEquals(0, session.gameStartsObserved());
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                session.tick(true, 1, true));
    }

    @Test
    void markStartAwardedOnIdleIsNoOp() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.markStartAwarded();
        assertEquals(GameStartRecipeUnlockPolicy.Phase.IDLE, session.phase(),
                "没观测到开局时 mark 不能把状态推进到 STARTED");
    }

    @Test
    void waitCountersAreExposed() {
        GameStartRecipeUnlockPolicy.Session session = session();
        session.tick(true, 0, true);
        session.tick(true, 1, true);
        session.markStartAwarded();
        session.join(true, true, true);
        assertEquals(0, session.waitsForPlayersLogs());
        session.countWaitLog();
        session.countWaitLog();
        assertEquals(2, session.waitsForPlayersLogs());
    }

    @Test
    void staticTickHelperIsNullSafe() {
        assertEquals(GameStartRecipeUnlockPolicy.Action.NONE,
                GameStartRecipeUnlockPolicy.tick(null, false, 0, true),
                "session==null 时退化为一次性状态但不抛异常");
        assertEquals(GameStartRecipeUnlockPolicy.Action.AWARD_START_BATCH,
                GameStartRecipeUnlockPolicy.tick(null, true, 1, true));
    }

    // ------------------------------------------------------------------ 配置（recipeBook 段）

    @Test
    void configDefaultsEnableBothSwitches() {
        GameplayConfig config = new GameplayConfig();
        assertNotNull(config.recipeBook, "recipeBook 段默认存在");
        assertTrue(config.recipeBook.unlockAllOnGameStart, "默认开局解锁全部配方");
        assertTrue(config.recipeBook.unlockAllForLateJoiners, "默认迟到进服补发");
        String text = config.describe();
        assertTrue(text.contains("recipeBook.unlockAllOnGameStart=true"), text);
        assertTrue(text.contains("recipeBook.unlockAllForLateJoiners=true"), text);
    }

    @Test
    void configSanitizeRestoresMissingRecipeBookSection() {
        GameplayConfig config = new GameplayConfig();
        config.recipeBook = null;
        config.sanitize(LOG);
        assertNotNull(config.recipeBook, "recipeBook 段缺失时补默认值");
        assertTrue(config.recipeBook.unlockAllOnGameStart);
        assertTrue(config.recipeBook.unlockAllForLateJoiners);
    }

    @Test
    void configKeepsExplicitlyDisabledSwitches() {
        GameplayConfig config = new GameplayConfig();
        config.recipeBook.unlockAllOnGameStart = false;
        config.recipeBook.unlockAllForLateJoiners = false;
        config.sanitize(LOG);
        assertFalse(config.recipeBook.unlockAllOnGameStart, "显式关闭不能被 sanitize 改回默认");
        assertFalse(config.recipeBook.unlockAllForLateJoiners);
    }

    @Test
    void policyConstantsAreSane() {
        assertEquals(20, GameStartRecipeUnlockPolicy.CHECK_INTERVAL_TICKS,
                "开局检测间隔 20 tick（1 秒）");
        assertEquals(2, GameStartRecipeUnlockPolicy.END_DEBOUNCE_CHECKS,
                "对局结束需连续 2 次 false 确认（40 tick 抖动容忍）");
    }
}
