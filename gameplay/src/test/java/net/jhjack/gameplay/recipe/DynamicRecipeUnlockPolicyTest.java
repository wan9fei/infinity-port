package net.jhjack.gameplay.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link DynamicRecipeUnlockPolicy} 的纯 JVM 单测（0.9.30）。
 *
 * <p>不加载任何 Minecraft 运行时类：只断言「快照 → 决策」的状态机与批量汇总，
 * 覆盖空玩家、幂等、current==null、配方缺失不崩、换卡后重发等路径。
 * 真实的 {@code ServerPlayer#awardRecipesByKey} 发包由 dev 服务器 e2e 覆盖。
 */
class DynamicRecipeUnlockPolicyTest {

    private static final String BOOK = "infinity_gameplay:dynamic_silk_touch_book";
    private static final String BOTTLE = "infinity_gameplay:dynamic_experience_bottle";
    private static final List<String> REQUIRED = List.of(BOOK, BOTTLE);

    private static DynamicRecipeUnlockPolicy.Snapshot snapshot(
            boolean hasCurrentSet,
            boolean datapackActive,
            boolean reloadPending,
            List<String> recipesInManager,
            List<String> playerKnownKeys) {
        return new DynamicRecipeUnlockPolicy.Snapshot(
                hasCurrentSet, datapackActive, reloadPending, REQUIRED, recipesInManager, playerKnownKeys);
    }

    /** 数据包模式已生效、重载已完成、配方都在 manager 里的快照。 */
    private static DynamicRecipeUnlockPolicy.Snapshot ready(List<String> playerKnownKeys) {
        return snapshot(true, true, false, REQUIRED, playerKnownKeys);
    }

    // ------------------------------------------------------------------ 边界/不崩

    @Test
    void nullSnapshotSkipsWithoutThrowing() {
        DynamicRecipeUnlockPolicy.Plan plan = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, null);
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_NO_CURRENT, plan.action());
        assertFalse(plan.shouldAward());
        assertEquals(0, DynamicRecipeUnlockPolicy.planBatch(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, null).actions().size());
    }

    @Test
    void noCurrentSetSkips() {
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_NO_CURRENT,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP,
                        DynamicRecipeUnlockPolicy.Snapshot.empty()).action());
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_NO_CURRENT,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE,
                        snapshot(false, true, false, REQUIRED, REQUIRED)).action());
    }

    @Test
    void nullListsAreNormalized() {
        DynamicRecipeUnlockPolicy.Snapshot snapshot = new DynamicRecipeUnlockPolicy.Snapshot(
                true, true, false, null, null, null);
        assertEquals(List.of(), snapshot.requiredKeys());
        assertEquals(List.of(), snapshot.recipesInManager());
        assertEquals(List.of(), snapshot.playerKnownKeys());
        assertFalse(snapshot.recipesReady(), "空必需 key 不算就绪");
        assertEquals(List.of(), snapshot.missingFromManager());
        assertEquals(List.of(), snapshot.missingKnown());
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_RECIPES_MISSING,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.JOIN, snapshot).action());
    }

    @Test
    void emptyRequiredKeysSkipsAndWarns() {
        DynamicRecipeUnlockPolicy.Snapshot snapshot = new DynamicRecipeUnlockPolicy.Snapshot(
                true, true, false, List.of(), REQUIRED, REQUIRED);
        DynamicRecipeUnlockPolicy.Plan plan = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE, snapshot);
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_RECIPES_MISSING, plan.action());
        assertTrue(plan.worthWarning());
    }

    // ------------------------------------------------------------------ 前置条件

    @Test
    void fallbackModeSkipsAndWarns() {
        DynamicRecipeUnlockPolicy.Plan plan = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.JOIN,
                snapshot(true, false, false, REQUIRED, List.of()));
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_NOT_DATAPACK, plan.action());
        assertTrue(plan.worthWarning(), "运行期注入回退模式值得 WARN 说明无法解锁");
        assertFalse(plan.shouldAward());
    }

    @Test
    void reloadPendingWaits() {
        for (DynamicRecipeUnlockPolicy.Trigger trigger : DynamicRecipeUnlockPolicy.Trigger.values()) {
            assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_RELOAD_PENDING,
                    DynamicRecipeUnlockPolicy.plan(trigger,
                            snapshot(true, true, true, REQUIRED, List.of())).action(),
                    "重载进行中必须等 whenComplete：" + trigger);
        }
    }

    @Test
    void missingRecipeInManagerSkipsAndWarns() {
        DynamicRecipeUnlockPolicy.Snapshot snapshot =
                snapshot(true, true, false, List.of(BOOK), List.of());
        DynamicRecipeUnlockPolicy.Plan plan = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE, snapshot);
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_RECIPES_MISSING, plan.action());
        assertTrue(plan.worthWarning());
        assertEquals(List.of(BOTTLE), snapshot.missingFromManager(), "缺失的 key 应能列出来打 WARN");
        assertFalse(snapshot.recipesReady());
    }

    // ------------------------------------------------------------------ JOIN / tick 幂等

    @Test
    void joinAwardsWhenNothingKnown() {
        DynamicRecipeUnlockPolicy.Plan plan = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, ready(List.of()));
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD, plan.action());
        assertTrue(plan.shouldAward());
        assertFalse(plan.worthWarning());
    }

    @Test
    void joinAwardsWhenPartiallyKnown() {
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.JOIN,
                        ready(List.of(BOOK))).action());
        assertEquals(List.of(BOTTLE), ready(List.of(BOOK)).missingKnown());
    }

    @Test
    void joinIsIdempotentWhenAllKnown() {
        for (int i = 0; i < 5; i++) {
            assertEquals(DynamicRecipeUnlockPolicy.Action.NO_OP,
                    DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.JOIN,
                            ready(REQUIRED)).action(),
                    "已解锁的玩家进服不应重复发包（第 " + i + " 次）");
        }
    }

    @Test
    void tickTopUpIsIdempotentWhenAllKnown() {
        for (int i = 0; i < 5; i++) {
            assertEquals(DynamicRecipeUnlockPolicy.Action.NO_OP,
                    DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP,
                            ready(REQUIRED)).action(),
                    "每 40 tick 的补发对已解锁玩家应是空操作（第 " + i + " 次）");
        }
    }

    @Test
    void tickTopUpAwardsLatePlayer() {
        // 迟到玩家（重载完成后才进服/漏发）：JOIN 没拿到，补发时发现缺 key → AWARD。
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP,
                        ready(List.of())).action());
    }

    // ------------------------------------------------------------------ 换卡重发

    @Test
    void reloadCompleteAlwaysAwards() {
        // 换卡后配方 id 相同、内容变了：已解锁的玩家也要在重载完成后 award 一次（服务端幂等，客户端
        // 已由原版 PlayerList#reloadResources 全量重发配方书刷新内容）。
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE,
                        ready(REQUIRED)).action());
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE,
                        ready(List.of())).action());
    }

    @Test
    void reloadLifecycleStateMachine() {
        DynamicRecipeUnlockPolicy.Trigger tick = DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP;
        DynamicRecipeUnlockPolicy.Trigger reload = DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE;

        // 1) 换卡：数据包已重写，热重载进行中（RecipeManager 还是旧的）→ 不能解锁。
        assertEquals(DynamicRecipeUnlockPolicy.Action.SKIP_RELOAD_PENDING,
                DynamicRecipeUnlockPolicy.plan(tick, snapshot(true, true, true, REQUIRED, REQUIRED)).action());
        // 2) whenComplete 成功：新配方都在 manager 里 → 对在线玩家 award（旧的已解锁也要重发）。
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(reload, snapshot(true, true, false, REQUIRED, REQUIRED)).action());
        // 3) 之后每 40 tick 补发：已解锁玩家 NO_OP，不再发包。
        assertEquals(DynamicRecipeUnlockPolicy.Action.NO_OP,
                DynamicRecipeUnlockPolicy.plan(tick, snapshot(true, true, false, REQUIRED, REQUIRED)).action());
        // 4) 迟到玩家补发：缺 key → AWARD。
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(tick, snapshot(true, true, false, REQUIRED, List.of())).action());
    }

    // ------------------------------------------------------------------ 批量汇总

    @Test
    void emptyBatchCountsAreZero() {
        DynamicRecipeUnlockPolicy.Batch batch = DynamicRecipeUnlockPolicy.planBatch(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, List.of());
        assertTrue(batch.actions().isEmpty());
        assertEquals(0, batch.awards());
        assertEquals(0, batch.noOps());
        assertEquals(0, batch.skipped());
        assertEquals(0, batch.warnings());
        assertFalse(batch.anyAward());
        assertSame(batch.trigger(), DynamicRecipeUnlockPolicy.Trigger.JOIN);
    }

    @Test
    void batchAggregatesMixedPlayers() {
        List<DynamicRecipeUnlockPolicy.Snapshot> players = List.of(
                ready(List.of()),                                          // 新玩家 → AWARD
                ready(REQUIRED),                                           // 已解锁 → NO_OP
                snapshot(true, true, false, List.of(BOOK), List.of()),     // 配方不全 → SKIP+WARN
                DynamicRecipeUnlockPolicy.Snapshot.empty(),                // 无 current → SKIP
                snapshot(true, false, false, REQUIRED, List.of()),         // 回退模式 → SKIP+WARN
                ready(List.of(BOOK)));                                     // 缺一个 → AWARD
        DynamicRecipeUnlockPolicy.Batch batch = DynamicRecipeUnlockPolicy.planBatch(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, players);
        assertEquals(6, batch.actions().size());
        assertEquals(2, batch.awards());
        assertEquals(1, batch.noOps());
        assertEquals(3, batch.skipped());
        assertEquals(2, batch.warnings());
        assertTrue(batch.anyAward());
    }

    @Test
    void batchReloadCompleteAwardsEveryReadyPlayer() {
        List<DynamicRecipeUnlockPolicy.Snapshot> players = List.of(
                ready(REQUIRED), ready(List.of()), ready(List.of(BOOK)));
        DynamicRecipeUnlockPolicy.Batch batch = DynamicRecipeUnlockPolicy.planBatch(
                DynamicRecipeUnlockPolicy.Trigger.RELOAD_COMPLETE, players);
        assertEquals(3, batch.awards(), "重载完成后 3 名玩家都应 award（内容可能已变）");
        assertEquals(0, batch.noOps());
    }

    @Test
    void batchNullTriggerAndNullListAreSafe() {
        DynamicRecipeUnlockPolicy.Batch batch = DynamicRecipeUnlockPolicy.planBatch(null, null);
        assertNotNull(batch);
        assertEquals(DynamicRecipeUnlockPolicy.Trigger.TICK_TOPUP, batch.trigger());
        assertEquals(0, batch.awards());
    }

    @Test
    void nullTriggerDefaultsWithoutThrowing() {
        assertEquals(DynamicRecipeUnlockPolicy.Action.NO_OP,
                DynamicRecipeUnlockPolicy.plan(null, ready(REQUIRED)).action());
        assertEquals(DynamicRecipeUnlockPolicy.Action.AWARD,
                DynamicRecipeUnlockPolicy.plan(null, ready(List.of(BOOK))).action());
    }

    @Test
    void planIsPureForRepeatedCalls() {
        DynamicRecipeUnlockPolicy.Snapshot snapshot = ready(List.of(BOOK));
        DynamicRecipeUnlockPolicy.Plan first = DynamicRecipeUnlockPolicy.plan(
                DynamicRecipeUnlockPolicy.Trigger.JOIN, snapshot);
        for (int i = 0; i < 10; i++) {
            assertEquals(first.action(), DynamicRecipeUnlockPolicy.plan(
                    DynamicRecipeUnlockPolicy.Trigger.JOIN, snapshot).action());
        }
        assertEquals(List.of(BOOK), snapshot.playerKnownKeys(), "策略不应改动输入快照");
    }

    @Test
    void snapshotHelpers() {
        DynamicRecipeUnlockPolicy.Snapshot full = ready(REQUIRED);
        assertTrue(full.recipesReady());
        assertTrue(full.allKnown());
        assertEquals(List.of(), full.missingKnown());
        assertEquals(List.of(), full.missingFromManager());

        DynamicRecipeUnlockPolicy.Snapshot partial = ready(List.of());
        assertTrue(partial.recipesReady());
        assertFalse(partial.allKnown());
        assertEquals(REQUIRED, partial.missingKnown());
    }

    // ------------------------------------------------------------------ 补发闸门

    @Test
    void topUpCadenceFiresEveryInterval() {
        DynamicRecipeUnlockPolicy.TopUpCadence cadence = new DynamicRecipeUnlockPolicy.TopUpCadence(5);
        assertFalse(cadence.tick());
        assertFalse(cadence.tick());
        assertFalse(cadence.tick());
        assertFalse(cadence.tick());
        assertTrue(cadence.tick(), "第 5 tick 应放行");
        assertEquals(0, cadence.ticksSinceLast());

        int fires = 0;
        for (int i = 0; i < 50; i++) {
            if (cadence.tick()) {
                fires++;
            }
        }
        assertEquals(10, fires, "50 tick 内(间隔 5)应放行 10 次");
    }

    @Test
    void topUpCadenceClampsInvalidInterval() {
        DynamicRecipeUnlockPolicy.TopUpCadence zero = new DynamicRecipeUnlockPolicy.TopUpCadence(0);
        assertEquals(1, zero.intervalTicks());
        for (int i = 0; i < 3; i++) {
            assertTrue(zero.tick(), "非法间隔 0 应按 1 处理（每 tick 放行）");
        }
        DynamicRecipeUnlockPolicy.TopUpCadence negative = new DynamicRecipeUnlockPolicy.TopUpCadence(-7);
        assertEquals(1, negative.intervalTicks());
        assertTrue(negative.tick());
    }

    @Test
    void topUpCadenceReset() {
        DynamicRecipeUnlockPolicy.TopUpCadence cadence = new DynamicRecipeUnlockPolicy.TopUpCadence();
        assertEquals(40, cadence.intervalTicks());
        for (int i = 0; i < 39; i++) {
            assertFalse(cadence.tick());
        }
        assertTrue(cadence.tick());
        cadence.reset();
        assertEquals(0, cadence.ticksSinceLast());
        for (int i = 0; i < 39; i++) {
            assertFalse(cadence.tick());
        }
        assertTrue(cadence.tick(), "reset 后应重新按间隔放行");
    }

    @Test
    void topUpIntervalMatchesCardPoll() {
        assertEquals(40, DynamicRecipeUnlockPolicy.TOPUP_INTERVAL_TICKS);
        assertEquals(DynamicRecipeUnlockPolicy.TOPUP_INTERVAL_TICKS,
                new DynamicRecipeUnlockPolicy.TopUpCadence().intervalTicks());
    }
}
