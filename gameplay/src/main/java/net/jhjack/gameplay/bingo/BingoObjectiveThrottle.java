package net.jhjack.gameplay.bingo;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;

/**
 * Bingo 目标判定的 tick 节流（gameplay 0.9.13）。
 *
 * <h2>为什么需要</h2>
 *
 * <p>2026-11-22 线上 45 秒 JFR（{@code settings=profile}）显示：{@code Server thread} 采样里有
 * <b>67%</b>落在 Bingo 的目标判定里，热点是
 * {@code kotlin.sequences.TransformingSequence$iterator$1.hasNext()}（21.9%）、
 * {@code ItemStackImpl.getContainerInventory()}（5.5%）、{@code Inventory.getItem(int)}（4.7%）。
 * 完整调用链：
 *
 * <pre>
 * ServerTickEvents.START -&gt; EventBus.emit -&gt; ScoredItemCheck._init_$lambda$1(TickEvent)
 *   -&gt; ScoredItemCheck.tickCard(BingoCard) -&gt; BingoObjectiveManager.tick -&gt; ItemObjectiveManager.tick
 *      -&gt; toList(sequence) -&gt; InventoryVisitorKt.allHeldStacks
 *         -&gt; 每个在线玩家的整个背包（含潜影盒/收纳袋等嵌套容器）展开成 List
 * </pre>
 *
 * <p>Bingo 2.15.1 在 PLAYING 期间按卡检查目标，原先每个非永久物品目标都会重新展开全员背包。
 * 现在单次判定共享一次背包快照。按卡节流还能节约其余的匹配与计分开销。
 *
 * <h2>为什么按 tick 而不是按毫秒</h2>
 *
 * <p>第一版按毫秒节流（50 ms）在线上实测<b>完全没有效果</b>：服务器正常就是 20 TPS（50 ms/tick），
 * 每次调用刚好跨过 50 ms 阈值，于是永远放行。改用「服务器 tick 计数 + 间隔 tick 数」后语义稳定，
 * 不受 TPS 高低影响。
 *
 * <h2>节流强度</h2>
 *
 * <p>每张活跃卡按 UUID 独立计时。若共用一个上次执行时间，卡顺序固定时只有第一张会计分。
 * 默认每 3 tick 检查一次（20 TPS 时约 0.15 秒），0 关闭节流。
 */
public final class BingoObjectiveThrottle {

    /** 默认节流间隔（tick）；{@code 0} = 不节流。 */
    public static final int DEFAULT_INTERVAL_TICKS = 3;

    /** 配置允许的上限（tick），再大判定延迟就肉眼可见了。 */
    public static final int MAX_INTERVAL_TICKS = 20;

    /** {@code lastRunTick} 的「还没跑过」哨兵值。 */
    private static final long NEVER = Long.MIN_VALUE;

    private BingoObjectiveThrottle() {}

    /** 当前服务器 tick 计数，由 {@code GameplayMod} 在 START_SERVER_TICK 推进。 */
    private static long gameTick;

    private static final Map<UUID, Long> lastRunByCard = new HashMap<>();

    /** 诊断计数：真正执行了多少次 / 跳过了多少次。 */
    private static long ranCount;
    private static long skippedCount;
    private static long snapshotCount;
    private static long playerScans;

    static void recordSnapshot(int players) {
        snapshotCount++;
        playerScans += players;
    }

    /** 每个服务器 tick 调用一次（{@code START_SERVER_TICK}，早于 Bingo 自己的 tick 事件）。 */
    public static void onServerTick() {
        gameTick++;
        if (gameTick % 200L == 0 && !lastRunByCard.isEmpty()) {
            lastRunByCard.values().removeIf(last -> gameTick - last > MAX_INTERVAL_TICKS);
        }
    }

    /**
     * 本次 {@code tickCard} 是否应当跳过。
     *
     * <p>主线程单线程调用，读-判-写无锁即可。
     */
    public static boolean shouldSkip(UUID cardId) {
        int intervalTicks = intervalTicks();
        long now = gameTick;
        long lastRunTick = lastRunByCard.getOrDefault(cardId, NEVER);
        if (shouldSkipAt(now, lastRunTick, intervalTicks)) {
            skippedCount++;
            return true;
        }
        lastRunByCard.put(cardId, now);
        ranCount++;
        return false;
    }

    /**
     * 纯函数版本，便于单测。
     *
     * @param intervalTicks {@code <= 0} 表示不节流（永远不跳过）
     * @param lastRunTick  上一次执行的 tick；{@link #NEVER} 表示「还没执行过」（第一次一定执行）
     */
    public static boolean shouldSkipAt(long nowTick, long lastRunTick, int intervalTicks) {
        if (intervalTicks <= 0 || lastRunTick == NEVER) {
            return false;
        }
        if (nowTick < lastRunTick) {
            // tick 计数回退（例如服务器重启后复用静态状态）：放行，别把判定永久卡死。
            return false;
        }
        return nowTick - lastRunTick < intervalTicks;
    }

    /** 当前生效的间隔（tick）；配置不可用时退回 {@link #DEFAULT_INTERVAL_TICKS}。 */
    public static int intervalTicks() {
        try {
            GameplayConfig config = GameplayManager.get().config();
            if (config == null || config.bingo == null) {
                return DEFAULT_INTERVAL_TICKS;
            }
            return config.bingo.objectiveTickIntervalTicks;
        } catch (Throwable t) {
            return DEFAULT_INTERVAL_TICKS;
        }
    }

    /** 诊断用：真正执行的目标判定次数。 */
    public static long ranCount() {
        return ranCount;
    }

    /** 诊断用：被节流跳过的目标判定次数。 */
    public static long skippedCount() {
        return skippedCount;
    }

    /** 关服/测试用。 */
    public static void reset() {
        gameTick = 0L;
        lastRunByCard.clear();
        ranCount = 0L;
        skippedCount = 0L;
        snapshotCount = 0L;
        playerScans = 0L;
    }

    /** 诊断字符串（{@code /gameplay status} 与调试日志用）。 */
    public static String describe() {
        return "bingoThrottle[interval=" + intervalTicks() + "t ran=" + ranCount
                + " skipped=" + skippedCount + " snapshots=" + snapshotCount
                + " playerScans=" + playerScans + "]";
    }
}
