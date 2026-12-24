package net.jhjack.gameplay.relay;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplaySupport;
import net.jhjack.infinity.InfinityMod;
import net.jhjack.infinity.server.DimensionAttributes;
import net.jhjack.infinity.world.DimensionManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.jhjack.infinity.server.PerformanceGuard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 0.3.0 唯一的玩法逻辑：<b>relay 接力者每次轮换时，把该队送进一个新的随机 infinity 维度。</b>
 *
 * <p>数据来源只有 relay 的公开方法（{@link RelayBridge#snapshot()} 里的
 * {@code RelayRuntime#currentRunnerId()}）：每 tick 轮询每队接力者，发生变化 = 发生交接，
 * 在 Relay 完成交接后检查预加载结果，落点就绪就可在同一 tick 换维。
 * 只有无预告路径才额外延迟 {@code relay.hopDelayTicks}（默认 10 tick）。
 *
 * <p><b>0.9.18「skip 后未传维」修复</b>：交接检测不再因为节流而直接丢弃（0.9.11 的
 * {@code relay.hopMinIntervalSeconds} 曾把 &lt; 30 秒内的交接直接 {@code continue} 掉，
 * 而 {@code lastRunner} 已更新 → 这次交接永久漏跳）。现在：
 * <ul>
 *   <li>Bingo 模式自然交接不节流；skip/back/remove 由非正常切换标记拦截，不换维；</li>
 *   <li>非 Bingo 模式保留节流性能意图，但改成<b>延后到 {@code lastHop + minInterval}</b> 执行，
 *       绝不丢弃；</li>
 *   <li>到期时若暂时没有在线接力者（COUNTDOWN/WAITING 窗口），任务保留并每 20 tick 重试；</li>
 *   <li>watchdog 隔离仍是「本 tick立即跳维」，不被其它队伍的延迟拖住。</li>
 * </ul>
 * 调度逻辑抽到纯函数 {@link RelayHopScheduler}，由单测覆盖 skip/正常计时/watchdog/缺 runner 四种时序。
 *
 * <p>单人队没有交接对象，Relay 自己也不计时。本类沿用 Relay 的每棒时长，
 * 到点只换维，不换人。中途修改设置在下个回合生效。
 *
 * <p>Bingo 的队伍、颜色、胜负、HUD 全部由 relay-survival 1.42+ 内置的 Bingo 模式处理，
 * 本类<b>完全不知道 Bingo 的存在</b>；它只负责把 relay 的 Bingo 模式（或配置允许的其它模式）
 * 从「所有队共用一个原版世界」变成「每队一个随机 infinity 维度」。
 *
 * <p><b>线程</b>：所有世界变更只在 {@code END_SERVER_TICK}（服务器线程）执行。
 */
public final class RelayDimensionManager {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static final int CHECK_INTERVAL_TICKS = 20;

    private static final RelayDimensionManager INSTANCE = new RelayDimensionManager();

    public static RelayDimensionManager get() {
        return INSTANCE;
    }

    /**
     * {@code /relay vote} 触发跳维的结果（0.9.26）。
     *
     * <p>{@code accepted=true} 表示已排队。5 秒倒计时结束且落点就绪后，由
     * {@code runPendingHops} 传送；没有在线接力者的队伍会保留任务
     * （与 0.9.18 起的交接跳维同一套路径，不会永久丢）。
     */
    public record VoteSkipResult(boolean accepted, int queuedTeams, String message) {

        public static VoteSkipResult rejected(String message) {
            return new VoteSkipResult(false, 0, message);
        }
    }

    /**
     * {@code /relay switch} 单独切维的结果（队伍数 &gt; 2 时，每队每轮 1 次机会）。
     */
    public record SoloSwitchResult(boolean accepted, int teamIndex, String teamName, String message) {

        public static SoloSwitchResult rejected(String message) {
            return new SoloSwitchResult(false, -1, "", message);
        }
    }

    private MinecraftServer server;
    private boolean active;
    private boolean relayWasRunning;

    /** 队伍 → 上一次看到的接力者。 */
    private final Map<Integer, UUID> lastRunner = new HashMap<>();
    /** 队伍 → 本队当前分配的 infinity 维度 id。 */
    private final Map<Integer, Integer> assignedDim = new HashMap<>();
    /** 队伍 → 本队当前落点（拉回时用）。 */
    private final Map<Integer, BlockPos> assignedSpawn = new HashMap<>();
    /** 队伍 → 最近用过的维度（避免同一队重复）。 */
    private final Map<Integer, Deque<Integer>> recentDims = new HashMap<>();
    /** 已经历过「首次 hop」判断的队伍。 */
    private final Set<Integer> firstHopDone = new HashSet<>();
    /**
     * 待跳维排队表（0.9.18 起不再用「一个全局 tick + 一个 Set」，见 {@link RelayHopScheduler}）：
     * 每队独立到期 tick，Bingo 不节流、非 Bingo 节流只延后不丢弃、缺接力者保留重试。
     */
    private final RelayHopScheduler hopQueue = new RelayHopScheduler();
    private final RelayWarmups warmups = new RelayWarmups();
    private final Map<Integer, Object> teamRuntimes = new HashMap<>();

    /** teamIndex -> 已经因 watchdog 隔离而跳走的维度 id（防止同一维度重复触发）。 */
    private final Map<Integer, Integer> watchdogHopped = new HashMap<>();
    private final Map<Integer, SoloTurnClock> soloClocks = new HashMap<>();
    /** teamIndex -> tick of the last dimension hop (M36.8 hop rate limit). */
    private final Map<Integer, Integer> lastHopTick = new HashMap<>();

    /** 单人队最近一次输出的秒数（队伍 → 秒），避免每秒重复刷 actionbar。 */
    private final Map<Integer, Integer> soloLastShown = new HashMap<>();
    /** 队伍上一次看到的成员数，用于识别 2→1 缩编时继承剩余计时。 */
    private final Map<Integer, Integer> lastOrderSize = new HashMap<>();
    /** 本轮已使用过 {@code /relay switch} 单独切维机会的队伍索引集合（正常换棒/开局重置）。 */
    private final Set<Integer> soloSwitchUsedInTurn = new HashSet<>();
    /** 非正常切换（skip/back/remove）的状态协调器。 */
    private final RelayAbnormalSwitchTracker abnormalSwitchTracker = new RelayAbnormalSwitchTracker();

    private int tickCounter;
    private long lastHopAtTick = -1;

    /**
     * 成功跳维批次计数（0.9.26）：{@code /relay vote} 用它判断「已经换过维度」，从而清空上一轮的票。
     * 每次 {@code runPendingHops} 真正传送成功至少一支队伍就 +1；交接跳维、单人队计时跳维、
     * watchdog 跳维、{@code /gameplay hop}、投票跳维都走同一条路径，因此都会被它覆盖。
     */
    private int hopEpoch;

    private RelayDimensionManager() {}

    /** 当前是否处于 gameplay 接管 relay 换维的激活态（供 mixin 与其他模块查询）。 */
    public static boolean isManagingRelayActive() {
        return INSTANCE.active && INSTANCE.server != null;
    }

    /** 暴露非正常切换状态协调器给 {@code RelayRuntimeMixin}。 */
    public RelayAbnormalSwitchTracker abnormalSwitchTracker() {
        return abnormalSwitchTracker;
    }

    // ------------------------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------------------------

    public void onServerStarted(MinecraftServer server) {
        this.server = server;
        resetState("服务器启动");
    }

    public void onServerStopping() {
        resetState("服务器停止");
        server = null;
    }

    /** {@code END_SERVER_TICK}。 */
    public void onEndServerTick(MinecraftServer currentServer, GameplayConfig config) {
        if (!RelayBridge.isAvailable()) {
            return;
        }
        if (server == null || server != currentServer) {
            server = currentServer;
        }
        if (!config.relay.enabled) {
            if (active || !hopQueue.isEmpty()) {
                resetState("配置 relay.enabled=false");
            }
            return;
        }
        // Relay treats COUNTDOWN/WAITING/PAUSED as running. Finished teams may still have a
        // runtime, so don't let a pending transfer survive just because one is present.
        List<RelayTeamState> teams = RelayBridge.snapshot();
        boolean relayRunning = RelayBridge.isRunning();
        if (!relayRunning || teams.isEmpty()) {
            if (relayWasRunning || active || !hopQueue.isEmpty()) {
                LOG.info("[gameplay] relay 对局已结束，换维状态复位");
                resetState("relay 结束");
            }
            return;
        }
        boolean bingo = RelayBridge.isBingo();
        if (config.relay.bingoOnly && !bingo) {
            if (active || !hopQueue.isEmpty()) {
                LOG.info("[gameplay] relay 模式={} 不是 Bingo（bingoOnly=true），不接管维度", RelayBridge.modeName());
                resetState("非 Bingo 模式");
            }
            return;
        }
        relayWasRunning = true;
        active = true;
        tickCounter = currentServer.getTickCount();
        pruneStale(teams);
        // Bingo 每回合换新维度是硬规则（0.9.18）：节流只对非 Bingo 模式生效。
        // bingoOnly=true（默认）时能走到这里的就只有 Bingo，因此 hopMinIntervalSeconds 实际被忽略。
        detectWatchdogHops(teams, config);
        detectHandovers(teams, config, bingo);
        tickSoloTimers(teams, config);
        updateWarmups(teams, config);
        runPendingHops(teams, config);
        if (tickCounter % CHECK_INTERVAL_TICKS == 0 && config.relay.keepInAssignedDimension) {
            enforceAssignedDimensions(teams);
        }
    }

    // ------------------------------------------------------------------------------------
    // 交接检测 / 跳维
    // ------------------------------------------------------------------------------------

    /**
     * 主模组 watchdog 联动（0.9.4）：{@code PerformanceGuard} 把某个随机维度隔离（判定它拖慢服务器）时，
     * 不再等接力轮换，直接把该队伍送到<b>下一个维度</b>。
     *
     * <p><b>0.9.19 起主模组（M37）把「卡顿」拆成两类</b>（见
     * {@code mod/docs/handover/25-watchdog-entity-cleanup.md}）：
     *
     * <ul>
     *   <li><b>实体类卡顿</b>（维度内 {@code ItemEntity + FallingBlockEntity} 超过阈值，默认 1000）：
     *       主模组<b>原地清理</b>掉落物/下落方块（保留玩家丢出的与玩家附近 16 格内的物品），
     *       <b>不迁出玩家、不 quarantine</b> → {@code quarantined()} 不会出现该维度，本方法<b>不会命中</b>，
     *       队伍留在原维度继续接力。这是用户要求的改动（不能再「因为一堆掉落物」把整条接力路线跳走）。</li>
     *   <li><b>非实体类卡顿</b>（低于阈值 / 保留规则导致删不掉 / 扫描失败）：同一 tick 落回旧路径
     *       ——迁出玩家 + quarantine。{@code quarantined()} 语义与 M37 之前 <b>完全一致</b>，
     *       本方法照旧立即跳维（0.9.4 起的链路原样有效）。</li>
     * </ul>
     *
     * <p>因此这里<b>只消费 {@code quarantined()}</b>，不要把它扩展成「所有卡顿」的集合，也不要在
     * gameplay 侧重做实体清理/为了「实体类卡顿也跳维」改判定。
     *
     * <p>主模组的 watchdog 默认会在隔离时把玩家拉回主世界出生点；本方法在同一个 tick 周期内
     * 检测到 quarantine 后立即排队跳维（{@link RelayHopScheduler#queueNow}，到期 tick = 当前 tick），
     * 玩家最多在主世界停留 1 tick 就会被送进新维度。<b>0.9.18 起不再受其它队伍排队中的
     * 「交接延迟/节流延后」影响</b>（旧实现只有一个全局 {@code pendingHopAt}，别的队伍先排了队
     * 时 watchdog 也得跟着等）。
     *
     * <p>只处理「有在线接力者且正在运行」的队伍；其它队伍/未开局时不动。
     */
    private void detectWatchdogHops(List<RelayTeamState> teams, GameplayConfig config) {
        if (!config.relay.watchdogHop) {
            return;
        }
        Set<Integer> quarantined;
        try {
            quarantined = PerformanceGuard.quarantined();
        } catch (Throwable t) {
            return;
        }
        if (quarantined == null || quarantined.isEmpty()) {
            return;
        }
        for (RelayTeamState team : teams) {
            if (!team.hasRunner() || !team.isRunning()) {
                continue;
            }
            Integer assigned = assignedDim.get(team.teamIndex);
            int hit = -1;
            if (assigned != null && quarantined.contains(assigned)) {
                hit = assigned;
            } else {
                for (ServerPlayer member : team.members) {
                    int id = infinityDimensionId(member);
                    if (id >= 0 && quarantined.contains(id)) {
                        hit = id;
                        break;
                    }
                }
            }
            if (hit < 0) {
                continue;
            }
            Integer previous = watchdogHopped.get(team.teamIndex);
            if (previous != null && previous == hit) {
                continue;
            }
            watchdogHopped.put(team.teamIndex, hit);
            // 清掉旧分配：否则 enforceAssignedDimensions 会把接力者拉回被隔离的维度。
            assignedDim.remove(team.teamIndex);
            assignedSpawn.remove(team.teamIndex);
            // 立即执行：到期 tick = 当前 tick，本 tick 的 runPendingHops 就会处理（不等 hopDelayTicks）。
            releaseDestination(team.teamIndex);
            hopQueue.queueNow(team.teamIndex, tickCounter, RelayHopScheduler.HopReason.WATCHDOG);
            LOG.warn("[gameplay] 主模组 watchdog 隔离了维度 #{}（{}）：队伍 {}（{}）立即跳往下一个维度"
                            + "（不等待接力轮换）",
                    hit, DimensionManager.dimensionName(hit), team.teamIndex, team.teamName);
        }
    }

    /** 玩家所在维度若是 {@code infinity:dim_<id>} 返回 id，否则 -1。 */
    private static int infinityDimensionId(ServerPlayer player) {
        if (player == null) {
            return -1;
        }
        try {
            String path = player.level().dimension().identifier().getPath();
            if (!"infinity".equals(player.level().dimension().identifier().getNamespace())) {
                return -1;
            }
            if (path.startsWith("dim_")) {
                return Integer.parseInt(path.substring("dim_".length()));
            }
        } catch (Throwable ignored) {
            // 维度读不到就当不是随机维度
        }
        return -1;
    }

    /**
     * 检测「接力者变化 = 发生交接」，并给该队排队一次跳维。
     *
     * <p><b>0.9.18 修复</b>：这里<b>永远不再丢弃交接</b>。
     * <ul>
     *   <li>Bingo 模式（默认 {@code bingoOnly=true} 时唯一会接管的模式）：节流完全关闭，
     *       正常倒计时已预热的交接无需额外等待 {@code hopDelayTicks}；</li>
     *   <li>非 Bingo 模式：保留 {@code relay.hopMinIntervalSeconds} 的性能节流，但改成
     *       「延后到 {@code lastHopTick + minInterval} 再执行」而不是 0.9.11 的 {@code continue} 丢弃。
     *       旧实现丢弃后 {@code lastRunner} 已更新，后续 tick 不会重试，这次交接就永久漏跳；</li>
     *   <li>只有「首个接力者 + {@code hopOnStart=false}」按配置主动不跳（返回 -1），
     *       这是用户明确配置的行为，不是丢事件。</li>
     * </ul>
     */
    private void detectHandovers(List<RelayTeamState> teams, GameplayConfig config, boolean bingo) {
        int minTicks = RelayHopScheduler.minIntervalTicks(config.relay.hopMinIntervalSeconds, bingo);
        int hopDelay = Math.max(0, config.relay.hopDelayTicks);
        for (RelayTeamState team : teams) {
            if (!team.hasRunner() || !"RUNNING".equals(team.phase)) {
                // 等待/倒计时/接力者掉线：跳过（currentRunnerId 可能为 null / 接力者刚掉线）。
                // 注意：这里不更新 lastRunner，等运行态恢复后会补检测到本次交接。
                continue;
            }
            boolean abnormal = abnormalSwitchTracker.consumeAbnormalSwitch(team.teamIndex);
            UUID previous = lastRunner.get(team.teamIndex);
            if (team.runnerId.equals(previous)) {
                continue;
            }
            lastRunner.put(team.teamIndex, team.runnerId);
            // The next runner must never inherit the previous runner's lock or pending title.
            // An explicit request still belongs to the team and can re-enter the wait below.
            if (warmups.isWaiting(team.teamIndex)) endWaiting(team.teamIndex);
            if (abnormal && previous != null) {
                LOG.info("[gameplay] relay 队伍 {}（{}）发生非正常切换（skip/back/remove），本次不换维",
                        team.teamIndex, team.teamName);
                continue;
            }
            // 正常换棒/开局进入新轮次：重置该队的 /relay switch 单独切维额度。
            soloSwitchUsedInTurn.remove(team.teamIndex);
            ServerPlayer runner = team.member(team.runnerId);
            String runnerName = runner == null ? team.runnerId.toString() : runner.getScoreboardName();

            boolean first = !firstHopDone.contains(team.teamIndex);
            firstHopDone.add(team.teamIndex);
            Integer lastHop = lastHopTick.get(team.teamIndex);
            int delay = warmups.id(team.teamIndex) != null ? 0 : hopDelay;
            int dueTick = RelayHopScheduler.handoverDueTick(tickCounter, delay, lastHop, minTicks,
                    first, config.relay.hopOnStart);
            if (dueTick < 0) {
                LOG.info("[gameplay] relay 队伍 {}（{}）首个接力者 {}：hopOnStart=false，先留在原维度",
                        team.teamIndex, team.teamName, runnerName);
                continue;
            }

            // 0.9.18：先排队（无论多久以后执行），绝不因为「不足最小换维间隔」把交接吞掉。
            RelayHopScheduler.HopReason reason = first
                    ? RelayHopScheduler.HopReason.START
                    : RelayHopScheduler.HopReason.HANDOVER;
            hopQueue.queue(team.teamIndex, dueTick, reason);
            int waitTicks = dueTick - tickCounter;
            if (waitTicks > hopDelay) {
                // 非 Bingo 模式的节流命中了：延后执行，并明确打出「延后」日志（Bingo 下不会出现）。
                LOG.info("[gameplay] relay 队伍 {}（{}）检测到{}接力者 {}；距上次跳维 {} tick"
                                + "（换维间隔下限 {} tick），跳维延后 {} tick 执行（已排队，不丢弃）",
                        team.teamIndex, team.teamName, first ? "首个" : "新", runnerName,
                        lastHop == null ? "?" : tickCounter - lastHop, minTicks, waitTicks);
            } else {
                LOG.info("[gameplay] relay 队伍 {}（{}）检测到{}接力者 {}，{} tick 后跳维",
                        team.teamIndex, team.teamName, first ? "首个" : "新", runnerName, waitTicks);
            }
        }
    }

    private int chooseDestination(DimensionManager manager, int index, GameplayConfig.Relay cfg) {
        Set<Integer> forbidden = new HashSet<>(assignedDim.values());
        forbidden.addAll(warmups.destinations());
        return RelayHop.pickDimensionId(manager, index, forbidden, recentDims.get(index), cfg);
    }

    private void prepare(int index, GameplayConfig.Relay cfg, boolean command) {
        DimensionManager manager = InfinityMod.manager();
        if (manager == null || manager.server() != server) return;
        int tick = server.getTickCount();
        Integer id = warmups.id(index);
        if (id == null) {
            id = chooseDestination(manager, index, cfg);
            warmups.reserve(index, id);
            LOG.info("[gameplay] 预热换维 team={} id={} tick={}", index, id, tick);
        }
        if (warmups.requestDue(index, tick, command)) {
            try {
                manager.requestWarmup(id);
            } catch (RuntimeException ex) {
                // The next heartbeat retries. A due transfer still obeys the ready timeout.
                LOG.warn("[gameplay] 请求预热维度 {} 失败，将在下次续期重试", id, ex);
            }
        }
    }

    private void clearSwitchCountdown(int index) {
        if (warmups.displayChanged(index, 0)) {
            RelayBridge.publishSwitchCountdown(teamRuntimes.get(index), 0);
        }
    }

    private void beginWaiting(RelayTeamState team) {
        int index = team.teamIndex;
        if (!warmups.waitingChanged(index, true)) {
            // A pause/resume or a reconnect can clear Relay's flag between two snapshots.
            // Reassert only if Relay explicitly reports false. Do not restart the timeout.
            if (Boolean.FALSE.equals(RelayBridge.dimensionWaiting(team.runtime))) {
                RelayBridge.setDimensionWaiting(team.runtime, true);
            }
            return;
        }
        clearSwitchCountdown(index);
        if (!RelayBridge.setDimensionWaiting(team.runtime, true)) displaySwitch(team, -1);
        LOG.info("[gameplay] 等待换维 team={} id={} tick={}", index, warmups.id(index), tickCounter);
    }

    private void endWaiting(int index) {
        if (!warmups.waitingChanged(index, false)) return;
        RelayBridge.setDimensionWaiting(teamRuntimes.get(index), false);
        clearSwitchCountdown(index);
        LOG.info("[gameplay] 结束等待换维 team={} id={} tick={}", index, warmups.id(index),
                server == null ? tickCounter : server.getTickCount());
    }

    private void releaseDestination(int index) {
        endWaiting(index);
        clearSwitchCountdown(index);
        if (warmups.id(index) != null) {
            warmups.release(index, id -> {
                DimensionManager manager = InfinityMod.manager();
                if (manager == null || manager.server() != server) return;
                try {
                    manager.cancelWarmup(id);
                } catch (RuntimeException ex) {
                    LOG.warn("[gameplay] 释放维度 {} 的预热票失败", id, ex);
                }
            });
        }
    }

    private void displaySwitch(RelayTeamState team, int seconds) {
        if (!warmups.displayChanged(team.teamIndex, seconds)) return;
        if (RelayBridge.publishSwitchCountdown(team.runtime, seconds)) return;
        Component text = seconds < 0
                ? Component.literal("换维 · 正在准备落点").withStyle(ChatFormatting.AQUA)
                : switchClock(seconds);
        for (ServerPlayer player : team.members) player.sendSystemMessage(text, true);
    }

    /** Forecasting never queues a hop. A real runner change or solo deadline must still occur. */
    private void updateWarmups(List<RelayTeamState> teams, GameplayConfig config) {
        boolean frozen = RelayBridge.isWaiting();
        for (RelayTeamState team : teams) {
            int index = team.teamIndex;
            var reason = hopQueue.reasonOf(index);
            if (RelayHopScheduler.disabled(reason, config.relay.hopOnStart, config.relay.soloTurnTimer,
                    team.orderSize)) {
                hopQueue.onHopFailed(index);
                releaseDestination(index);
                reason = null;
            }
            boolean starting = "COUNTDOWN".equals(team.phase);
            boolean running = "RUNNING".equals(team.phase) && team.hasRunner() && !team.isWaiting() && !frozen;
            if (!running && reason != null) hopQueue.pause(index, tickCounter);
            int left = hopQueue.remaining(index, tickCounter);
            SoloTurnClock solo = soloClocks.get(index);
            boolean forecast = (running || (starting && !frozen)) && RelayHopScheduler.forecast(team.orderSize,
                    starting ? 0 : team.remainingTicks, starting || solo == null ? 0 : solo.remainingTicks(),
                    team.startCountdownSeconds, config.relay.hopOnStart);
            boolean needed = reason == null ? forecast : running && RelayHopScheduler.preparePending(reason, left);
            if (!needed) {
                releaseDestination(index);
                continue;
            }
            prepare(index, config.relay, false);
            if (left > 0 && RelayHopScheduler.isCommand(reason)) {
                displaySwitch(team, SoloClockStep.secondsLeft(left));
            }
        }
    }

    private void failHop(RelayTeamState team, String message) {
        int index = team.teamIndex;
        hopQueue.onHopFailed(index);
        releaseDestination(index);
        SoloTurnClock solo = soloClocks.get(index);
        if (solo != null && solo.remainingTicks() == 0) soloClocks.remove(index);
        Component text = Component.literal("换维 · " + message + "，留在当前维度").withStyle(ChatFormatting.YELLOW);
        for (ServerPlayer player : team.members) player.sendSystemMessage(text);
        LOG.warn("[gameplay] 队伍 {} 换维失败：{}", index, message);
    }

    /**
     * 到点后把所有待跳维的队伍送进新维度（竞速模式保证各队维度互不相同）。
     *
     * <p>0.9.18：排队项<b>只有三种离开队列的方式</b>：跳维成功、跳维失败（{@code RelayHop.Result
     * == null}，会打 error）、队伍从 relay 快照中消失（对局结束/被移除）。
     * 「排队期间暂时没有在线接力者」<b>不再丢弃</b>——0.9.17 前这里 {@code pendingTeams.clear()}
     * 之后直接 {@code continue}，relay 的 COUNTDOWN/WAITING 交接窗口正好没有 runner 时，
     * 这次交接的换维就永久丢了。现在改为保留任务、每
     * {@link RelayHopScheduler#MISSING_RUNNER_RETRY_TICKS} tick 重试，拿到在线接力者就立刻执行。
     */
    private void runPendingHops(List<RelayTeamState> teams, GameplayConfig config) {
        List<Integer> due = hopQueue.dueTeams(tickCounter);
        if (due.isEmpty()) {
            return;
        }
        List<Integer> ready = new ArrayList<>();
        List<Integer> deferred = new ArrayList<>();
        DimensionManager manager = InfinityMod.manager();
        for (int teamIndex : due) {
            RelayTeamState team = findTeam(teams, teamIndex);
            if (team == null) {
                releaseDestination(teamIndex);
                hopQueue.onHopped(teamIndex);
                LOG.info("[gameplay] relay 队伍 {} 已不在 relay 快照里，取消本次跳维排队", teamIndex);
                continue;
            }
            if (!RelayHopScheduler.canExecuteNow(team.hasRunner(), team.isWaiting())
                    || !"RUNNING".equals(team.phase) || RelayBridge.isWaiting()) {
                deferred.add(teamIndex);
                continue;
            }
            if (manager == null || manager.server() != server) {
                failHop(team, "维度服务不可用");
                continue;
            }
            if (!RelayHopScheduler.immediate(hopQueue.reasonOf(teamIndex))) {
                Integer id = warmups.id(teamIndex);
                RelayHopScheduler.Destination state;
                try {
                    state = RelayHopScheduler.destination(hopQueue.remaining(teamIndex, tickCounter),
                            id != null && manager.warmupReady(id), id == null || manager.warmupFailed(id));
                } catch (RuntimeException ex) {
                    LOG.warn("[gameplay] 检查队伍 {} 的预热落点失败", teamIndex, ex);
                    failHop(team, "检查落点失败");
                    continue;
                }
                if (state == RelayHopScheduler.Destination.WAIT) {
                    beginWaiting(team);
                    continue;
                }
                if (state != RelayHopScheduler.Destination.READY) {
                    failHop(team, state == RelayHopScheduler.Destination.TIMEOUT ? "落点准备超时" : "落点准备失败");
                    continue;
                }
            }
            ready.add(teamIndex);
        }

        if (!ready.isEmpty()) {
            int totalPlayers = totalPlayers(teams);
            LOG.info("[gameplay] 开始执行接力跳维：{} 支队伍{}", ready.size(),
                    teams.size() > 1 ? "（各队维度互不相同）" : "");
            int hopped = 0;
            for (int teamIndex : ready) {
                RelayTeamState team = findTeam(teams, teamIndex);
                RelayHopScheduler.HopReason reason = hopQueue.reasonOf(teamIndex);
                Deque<Integer> recent = recentDims.computeIfAbsent(teamIndex, key -> new ArrayDeque<>());
                int id = RelayHopScheduler.immediate(reason)
                        ? chooseDestination(manager, teamIndex, config.relay) : warmups.id(teamIndex);
                RelayHop.Result result;
                try {
                    result = RelayHop.hopTeam(server, team, id, recent, config.relay);
                } catch (RuntimeException ex) {
                    LOG.error("[gameplay] 队伍 {} 传送异常", teamIndex, ex);
                    result = null;
                } finally {
                    releaseDestination(teamIndex);
                }
                if (result == null) {
                    failHop(team, "传送失败");
                    continue;
                }
                hopQueue.onHopped(teamIndex);
                assignedDim.put(teamIndex, result.dimensionId());
                assignedSpawn.put(teamIndex, result.spawn());
                lastHopTick.put(teamIndex, tickCounter);
                lastHopAtTick = tickCounter;
                hopped++;
                if (config.relay.announce) {
                    // Different teams finish warming on different ticks. Only show
                    // the recipient's own destination, once, above their hotbar.
                    Component line = Component.literal("已抵达 · ").withStyle(ChatFormatting.AQUA)
                            .append(Component.literal("#" + result.dimensionId()).withStyle(ChatFormatting.WHITE));
                    for (ServerPlayer member : team.members) member.sendSystemMessage(line, true);
                }
                // Only a committed hop gets a hint. Keep it out of the countdown action bar,
                // even when this server hides the dimension number.
                if (DimensionAttributes.grantsFlight(result.dimensionId())) {
                    Component hint = Component.literal("本维度可飞行").withStyle(ChatFormatting.AQUA)
                            .append(Component.literal("，连按两次 ").withStyle(ChatFormatting.WHITE))
                            .append(Component.keybind("key.jump").withStyle(ChatFormatting.YELLOW))
                            .append(Component.literal(" 起飞。").withStyle(ChatFormatting.WHITE));
                    for (ServerPlayer member : team.members) {
                        if (!member.isRemoved()) member.sendSystemMessage(hint);
                    }
                }
                if (config.relay.soloTurnTimer && team != null && team.orderSize == 1) {
                    SoloTurnClock clock = soloClocks.get(teamIndex);
                    if ((clock != null && clock.remainingTicks() == 0)
                            || RelayHopScheduler.shouldResetSoloTimerOnHop(reason, totalPlayers, clock != null)) {
                        int fullTicks = RelayBridge.nextSoloTurnTicks(team, config.relay.soloTurnSeconds);
                        int left = syncSoloResetTicks(teams, teamIndex, fullTicks, totalPlayers);
                        soloClocks.put(teamIndex, new SoloTurnClock(fullTicks, left));
                        soloLastShown.remove(teamIndex);
                    }
                }
                // 注意：assignedDim 在这里已更新，下一支队伍计算 forbidden 时会把本队新维度包含进去。
            }
            LOG.info("[gameplay] 接力跳维批次完成：{} 队 -> {}", hopped, describeAssignment());
            if (hopped > 0) {
                // 0.9.26：任意成功跳维都会推进 epoch，/relay vote 据此清空上一轮的票
                // （投票跳维本身也不改变接力者/回合计时，不需要额外通知 relay）。
                hopEpoch++;
            }
        }

        for (int teamIndex : deferred) {
            long retryAt = hopQueue.onRunnerMissing(teamIndex, tickCounter);
            RelayTeamState team = findTeam(teams, teamIndex);
            String reason = team != null && team.isWaiting() && team.hasRunner()
                    ? "relay 等待交接期间暂缓"
                    : "暂时没有在线接力者";
            if (hopQueue.markMissingRunnerLogged(teamIndex)) {
                LOG.info("[gameplay] relay 队伍 {}（{}）在跳维排队期间{}，保留跳维任务：{} tick 后重试（不会丢弃）",
                        teamIndex, team == null ? "?" : team.teamName, reason, retryAt - tickCounter);
            } else {
                LOG.debug("[gameplay] relay 队伍 {} 仍在等待接力者，跳维任务保留（下次重试 tick {}）",
                        teamIndex, retryAt);
            }
        }
    }

    // ------------------------------------------------------------------------------------
    // 单人队计时（relay 对 order<=1 的队伍不计时）
    // ------------------------------------------------------------------------------------

    private void tickSoloTimers(List<RelayTeamState> teams, GameplayConfig config) {
        if (!config.relay.soloTurnTimer) {
            if (!soloClocks.isEmpty()) {
                LOG.info("[gameplay] relay.soloTurnTimer=false：停止单人队计时");
                clearSoloDisplays();
                soloClocks.clear();
                soloLastShown.clear();
            }
            return;
        }
        boolean waiting = RelayBridge.isWaiting();
        int totalPlayers = totalPlayers(teams);
        for (RelayTeamState team : teams) {
            Integer prevOrder = lastOrderSize.put(team.teamIndex, team.orderSize);
            boolean shrankFromMulti = prevOrder != null && prevOrder > 1 && team.orderSize == 1;
            ServerPlayer runner = team.orderSize == 1 && team.runnerId != null ? team.member(team.runnerId) : null;
            SoloClockStep step = SoloClockStep.decide(team.orderSize, team.isRunning(), team.phase,
                    waiting || warmups.isWaiting(team.teamIndex), runner != null);
            if (step == SoloClockStep.CLEAR) {
                abnormalSwitchTracker.consumeOrderShrinkToSolo(team.teamIndex);
                if (soloClocks.remove(team.teamIndex) != null) {
                    RelayBridge.publishSoloTimer(team.teamIndex, 0, 0, false, null);
                    soloLastShown.remove(team.teamIndex);
                    LOG.info("[gameplay] 队伍 {}（{}）不再是单人队（order={}），停止单人计时",
                            team.teamIndex, team.teamName, team.orderSize);
                }
                continue;
            }
            if (step == SoloClockStep.HOLD) continue;
            SoloTurnClock clock = soloClocks.get(team.teamIndex);
            boolean newlyInitialized = clock == null;
            if (newlyInitialized) {
                RelayAbnormalSwitchTracker.ShrinkClock shrink =
                        abnormalSwitchTracker.consumeOrderShrinkToSolo(team.teamIndex);
                // Relay already opened the current turn. A shrinking team keeps its pre-removal
                // clock, including earned time. Subsequent solo turns sample fresh settings.
                int fullTicks = shrink != null && shrink.turnTotalTicks() > 0
                        ? shrink.turnTotalTicks() : team.turnTotalTicks;
                if (fullTicks <= 0) fullTicks = RelayBridge.nextSoloTurnTicks(team, config.relay.soloTurnSeconds);
                RelayTeamState peer = findSyncPeerTeam(teams, team.teamIndex, fullTicks);
                int baseLeft = RelayHopScheduler.initialSoloTicks(
                        fullTicks,
                        shrink == null ? null : shrink.remainingTicks(),
                        team.remainingTicks,
                        shrankFromMulti,
                        peer == null ? null : peer.remainingTicks,
                        peer == null ? -1 : peer.turnTotalTicks,
                        totalPlayers);
                if (shrink != null || shrankFromMulti) {
                    LOG.info("[gameplay] 队伍 {}（{}）从多人缩减为单人，继承剩余计时 {} tick（约 {} 秒，不重置）",
                            team.teamIndex, team.teamName, baseLeft, SoloClockStep.secondsLeft(baseLeft));
                }
                clock = new SoloTurnClock(fullTicks, baseLeft);
                soloClocks.put(team.teamIndex, clock);
            }
            if (clock.remainingTicks() == 0 && hopQueue.contains(team.teamIndex)) continue;
            int fullTicks = clock.totalTicks;
            int left = clock.advance();
            int secondsLeft = SoloClockStep.secondsLeft(left);
            // Publish the first tick of each displayed second (including zero), not an unrelated
            // global tick phase. Only gameplay owns the deadline and queues the dimension hop.
            if (newlyInitialized || left == fullTicks - 1 || left % 20 == 0) {
                RelayBridge.setRemainingSeconds(team.teamIndex, secondsLeft);
                boolean switching = RelayHopScheduler.isCommand(hopQueue.reasonOf(team.teamIndex));
                if (!RelayBridge.publishSoloTimer(team.teamIndex, left, fullTicks, !switching, runner) && !switching) {
                    showSoloActionBar(team, secondsLeft);
                }
            }
            if (left <= 0) {
                LOG.info("[gameplay] 单人回合到点 → 跳维：队伍 {}（{}，接力者 {}），本回合 {} 秒",
                        team.teamIndex, team.teamName, team.runnerId, SoloClockStep.secondsLeft(fullTicks));
                hopQueue.queueNow(team.teamIndex, tickCounter, RelayHopScheduler.HopReason.SOLO_TIMER);
                soloSwitchUsedInTurn.remove(team.teamIndex);
            }
        }
    }

    private void showSoloActionBar(RelayTeamState team, int secondsLeft) {
        ServerPlayer runner = team.member(team.runnerId);
        if (runner == null) {
            return;
        }
        Integer previous = soloLastShown.put(team.teamIndex, secondsLeft);
        if (previous != null && previous == secondsLeft) {
            return;
        }
        Component message = switchClock(secondsLeft);
        try {
            // 26.3 没有 Player#displayClientMessage（1.21 的 API 已移除），actionbar 直接发包。
            runner.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(message));
        } catch (Throwable t) {
            LOG.debug("[gameplay] 给 {} 发送单人计时 actionbar 失败: {}", runner.getScoreboardName(), t.toString());
        }
    }

    private static Component switchClock(int seconds) {
        ChatFormatting color = seconds <= 1 ? ChatFormatting.RED
                : seconds <= 3 ? ChatFormatting.GOLD : ChatFormatting.YELLOW;
        return Component.literal("维度切换 · ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(SoloClockStep.formatTime(seconds)).withStyle(color));
    }

    // ------------------------------------------------------------------------------------
    // 维度约束
    // ------------------------------------------------------------------------------------

    /** 接力者跑出本队分配的维度时拉回来（末地/下界/主世界都算跑出去）。 */
    private void enforceAssignedDimensions(List<RelayTeamState> teams) {
        if (assignedDim.isEmpty() || RelayBridge.isWaiting()) {
            return;
        }
        for (RelayTeamState team : teams) {
            if (!team.hasRunner() || !"RUNNING".equals(team.phase) || warmups.isWaiting(team.teamIndex)) {
                continue;
            }
            Integer dimensionId = assignedDim.get(team.teamIndex);
            if (dimensionId == null) {
                continue;
            }
            ServerPlayer runner = team.member(team.runnerId);
            if (runner == null) {
                continue;
            }
            var assignedKey = DimensionManager.levelKey(dimensionId);
            if (runner.level().dimension().equals(assignedKey)) {
                continue;
            }
            LOG.info("[gameplay] relay 接力者 {} 离开了分配维度（{}），拉回 {}",
                    runner.getScoreboardName(), runner.level().dimension().identifier(),
                    DimensionManager.dimensionName(dimensionId));
            if (teleportBack(runner, team.teamIndex, dimensionId)) {
                runner.sendSystemMessage(Component.literal(
                        "换维 · 已返回本队维度 #" + dimensionId).withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    private boolean teleportBack(ServerPlayer runner, int teamIndex, int dimensionId) {
        DimensionManager manager = InfinityMod.manager();
        if (manager == null) {
            return false;
        }
        ServerLevel level = manager.levelIfPresent(dimensionId);
        if (level == null) {
            try {
                level = manager.getOrCreateNow(dimensionId);
            } catch (Throwable t) {
                LOG.error("[gameplay] 拉回时重建维度 {} 失败", dimensionId, t);
                return false;
            }
        }
        BlockPos spawn = assignedSpawn.get(teamIndex);
        if (spawn == null) {
            spawn = manager.spawnFor(dimensionId);
        }
        if (spawn == null) {
            return false;
        }
        return RelayHop.teleportTo(runner, level, spawn, "维度约束拉回");
    }

    // ------------------------------------------------------------------------------------
    // 命令
    // ------------------------------------------------------------------------------------

    /** {@code /gameplay hop}：强制所有队立刻跳维。 */
    public String hopNow() {
        if (!RelayBridge.isAvailable()) {
            return "未检测到 relay-survival。";
        }
        if (!RelayBridge.isRunning()) {
            return "relay 没有在运行，先 /relay bingo 或 /relay start。";
        }
        List<RelayTeamState> teams = RelayBridge.snapshot();
        pruneStale(teams);
        int queued = 0;
        for (RelayTeamState team : teams) {
            if (team.isRunning() && team.hasRunner()) {
                releaseDestination(team.teamIndex);
                hopQueue.queueNow(team.teamIndex, tickCounter, RelayHopScheduler.HopReason.MANUAL);
                queued++;
            }
        }
        if (queued == 0) {
            return "当前没有在线的接力者，无法跳维。";
        }
        LOG.info("[gameplay] 收到 /gameplay hop：{} 支队伍排队，本 tick 结束前执行", queued);
        return "已登记强制跳维：" + queued + " 支队伍将在本 tick 结束时各进入一个新的随机维度。";
    }

    private boolean scheduleCommand(RelayTeamState team, RelayHopScheduler.HopReason reason, GameplayConfig cfg) {
        if (!team.isRunning() || server == null
                || !hopQueue.queueCommand(team.teamIndex, server.getTickCount(), reason)) return false;
        endWaiting(team.teamIndex);
        teamRuntimes.put(team.teamIndex, team.runtime);
        if (team.hasRunner() && "RUNNING".equals(team.phase) && !RelayBridge.isWaiting()) {
            prepare(team.teamIndex, cfg.relay, true);
            displaySwitch(team, RelayHopScheduler.COMMAND_COUNTDOWN_TICKS / 20);
        }
        return true;
    }

    /**
     * {@code /gameplay switch [team]}：默认切换执行者本队的维度；传入队伍参数时切换指定队（或 {@code all} 全部队伍）。
     */
    public String switchTeamDimension(CommandSourceStack source, String teamArg) {
        if (!RelayBridge.isAvailable()) {
            return "未检测到 relay-survival。";
        }
        if (!RelayBridge.isRunning()) {
            return "relay 没有在运行，先 /relay bingo 或 /relay start。";
        }
        List<RelayTeamState> teams = RelayBridge.snapshot();
        if (teams.isEmpty()) {
            return "当前没有接力队伍。";
        }
        GameplayConfig cfg = GameplayManagerAccess.config();
        if (!cfg.relay.enabled || (cfg.relay.bingoOnly && !RelayBridge.isBingo())) {
            return "当前玩法未启用接力换维。";
        }
        pruneStale(teams);
        String trimmed = teamArg == null ? "" : teamArg.trim();
        if ("all".equalsIgnoreCase(trimmed) || "*".equals(trimmed) || "全部".equals(trimmed)) {
            int queued = 0;
            for (RelayTeamState team : teams) {
                if (scheduleCommand(team, RelayHopScheduler.HopReason.SWITCH, cfg)) queued++;
            }
            return queued == 0 ? "没有可新增的换维任务。" : queued + " 队将在 5 秒后换维。";
        }
        RelayTeamState target;
        if (trimmed.isEmpty()) {
            ServerPlayer player = source == null ? null : source.getPlayer();
            if (player == null) {
                return "控制台执行请指定队伍名或序号，例如：/gameplay switch red（全部队伍用 /gameplay switch all）。";
            }
            target = findPlayerTeam(teams, player.getUUID());
            if (target == null) {
                return "你当前不在任何活跃接力队伍中，请指定队伍参数（可用：" + formatTeamChoices(teams) + "）。";
            }
        } else {
            target = resolveTeam(teams, trimmed);
            if (target == null) {
                return "未找到队伍 \"" + trimmed + "\"（可用：" + formatTeamChoices(teams) + "，或 all）。";
            }
        }
        if (!target.hasRunner()) {
            return "队伍 #" + (target.teamIndex + 1) + "（" + target.teamName + "）当前没有在线接力者，无法切维。";
        }
        if (!scheduleCommand(target, RelayHopScheduler.HopReason.SWITCH, cfg)) {
            return "队伍已在换维或本局已结束。";
        }
        return target.teamName + " 将在 5 秒后换维。";
    }

    /** 提供给 Brigadier 命令补全的队伍名/序号候选。 */
    public List<String> suggestTeamTargets() {
        if (!RelayBridge.isAvailable()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (RelayTeamState team : RelayBridge.snapshot()) {
            if (team.teamName != null && !team.teamName.isBlank()) {
                out.add(team.teamName);
            }
            out.add(String.valueOf(team.teamIndex + 1));
        }
        out.add("all");
        return out;
    }

    public VoteSkipResult voteSkipNow() {
        if (!RelayBridge.isAvailable()) {
            return VoteSkipResult.rejected("未检测到 relay-survival。");
        }
        GameplayConfig config = GameplayManagerAccess.config();
        if (config == null || config.relay == null) {
            return VoteSkipResult.rejected("配置尚未初始化（服务器还没启动完）。");
        }
        if (!config.relay.enabled) {
            return VoteSkipResult.rejected("配置 relay.enabled=false，本模组不接管换维。");
        }
        if (!config.relay.voteSkipEnabled) {
            return VoteSkipResult.rejected("配置 relay.voteSkipEnabled=false，投票跳维已关闭。");
        }
        if (config.relay.bingoOnly && !RelayBridge.isBingo()) {
            return VoteSkipResult.rejected("当前 relay 模式不是 Bingo（relay.bingoOnly=true），本模组不接管换维。");
        }
        if (!RelayBridge.isRunning()) {
            return VoteSkipResult.rejected("relay 没有在对局中。");
        }
        List<RelayTeamState> teams = RelayBridge.snapshot();
        if (teams.isEmpty()) {
            return VoteSkipResult.rejected("当前没有接力队伍。");
        }
        pruneStale(teams);
        // Validate the entire vote before queueing any team. Never restart an existing countdown.
        for (RelayTeamState team : teams) {
            if (team.isRunning() && !hopQueue.acceptsCommand(team.teamIndex)) {
                return VoteSkipResult.rejected(team.teamName + " 正在换维，请稍后重试。");
            }
        }
        int queued = 0;
        for (RelayTeamState team : teams) {
            if (scheduleCommand(team, RelayHopScheduler.HopReason.VOTE, config)) queued++;
        }
        if (queued == 0) return VoteSkipResult.rejected("没有进行中的队伍。");
        int totalPlayers = totalPlayers(teams);
        String timerNote = totalPlayers <= 1 && config.relay.soloTurnTimer
                ? "单人计时重置" : "回合继续";
        LOG.info("[gameplay] /relay vote 通过 → {} 支队伍排队投票跳维（totalPlayers={}，{}）",
                queued, totalPlayers, timerNote);
        return new VoteSkipResult(true, queued, "5 秒后换维，" + timerNote);
    }

    /**
     * {@code /relay switch}：队伍数多于 2 队时，给每队每轮一次单独切维机会。
     */
    public SoloSwitchResult soloSwitchNow(CommandSourceStack source) {
        if (!RelayBridge.isAvailable()) {
            return SoloSwitchResult.rejected("未检测到 relay-survival。");
        }
        GameplayConfig config = GameplayManagerAccess.config();
        if (config == null || config.relay == null) {
            return SoloSwitchResult.rejected("配置尚未初始化（服务器还没启动完）。");
        }
        if (!config.relay.enabled) {
            return SoloSwitchResult.rejected("配置 relay.enabled=false，本模组不接管换维。");
        }
        if (config.relay.bingoOnly && !RelayBridge.isBingo()) {
            return SoloSwitchResult.rejected("当前 relay 模式不是 Bingo（relay.bingoOnly=true），本模组不接管换维。");
        }
        if (!RelayBridge.isRunning()) {
            return SoloSwitchResult.rejected("relay 没有在对局中，先 /relay bingo 或 /relay start。");
        }
        ServerPlayer player = source == null ? null : source.getPlayer();
        if (player == null) {
            return SoloSwitchResult.rejected("只有在线玩家可以使用 /relay switch（控制台请用 /gameplay switch <队伍>）。");
        }
        List<RelayTeamState> teams = RelayBridge.snapshot();
        if (teams.isEmpty()) {
            return SoloSwitchResult.rejected("当前没有接力队伍。");
        }
        if (!RelaySoloSwitchPolicy.isTeamCountEligible(teams.size())) {
            return SoloSwitchResult.rejected("只有队伍数量多于 2 队时才可使用 /relay switch（当前 "
                    + teams.size() + " 队请使用 /relay vote）。");
        }
        RelayTeamState team = findPlayerTeam(teams, player.getUUID());
        if (team == null) {
            return SoloSwitchResult.rejected("你不在任何活跃接力队伍中（旁观者/未分队玩家不能使用 /relay switch）。");
        }
        if (!team.hasRunner()) {
            return SoloSwitchResult.rejected("队伍 #" + (team.teamIndex + 1) + "（" + team.teamName
                    + "）当前没有在线接力者，无法切维。");
        }
        pruneStale(teams);
        if (soloSwitchUsedInTurn.contains(team.teamIndex)) {
            return SoloSwitchResult.rejected("队伍 #" + (team.teamIndex + 1) + "（" + team.teamName
                    + "）本轮的单独切维机会已用完（正常换棒后重置）。");
        }
        if (!scheduleCommand(team, RelayHopScheduler.HopReason.SWITCH, config)) {
            return SoloSwitchResult.rejected("本队已在换维或本局已结束。");
        }
        soloSwitchUsedInTurn.add(team.teamIndex);
        LOG.info("[gameplay] /relay switch → 玩家 {} 为队伍 #{} {} 触发本轮单独切维",
                player.getScoreboardName(), team.teamIndex, team.teamName);
        return new SoloSwitchResult(true, team.teamIndex, team.teamName,
                team.teamName + " 已使用本轮机会，5 秒后换维。");
    }

    /** 成功跳维批次计数（0.9.26，{@code /relay vote} 用于清票；只读）。 */
    public int hopEpoch() {
        return hopEpoch;
    }

    /** {@code /gameplay status} 的 relay 段。 */
    public String status() {
        if (!RelayBridge.isAvailable()) {
            return "relay-survival：未安装";
        }
        StringBuilder sb = new StringBuilder();
        boolean running = RelayBridge.isRunning();
        sb.append("relay-survival：已安装，").append(running ? "对局进行中" : "未运行");
        if (running) {
            sb.append("，模式=").append(RelayBridge.modeName())
                    .append("，本轮剩余 ").append(Math.max(0, RelayBridge.remainingSeconds())).append(" 秒");
        }
        GameplayConfig config = GameplayManagerAccess.config();
        sb.append('\n').append("自动跳维：").append(config.relay.enabled ? "开启" : "关闭")
                .append(config.relay.bingoOnly ? "（仅 Bingo 模式）" : "（所有 relay 模式）")
                .append("，hopOnStart=").append(config.relay.hopOnStart)
                .append("，hopMinInterval=").append(config.relay.hopMinIntervalSeconds)
                .append("s（仅非 Bingo 生效；Bingo 不节流）")
                .append("，moveSpectators=").append(config.relay.moveSpectators)
                .append("，keepInAssigned=").append(config.relay.keepInAssignedDimension)
                .append("，watchdogHop=").append(config.relay.watchdogHop);
        sb.append('\n').append("单人队计时：").append(describeSoloTimers(running));
        if (lastHopAtTick >= 0) {
            sb.append('\n').append("上次跳维：").append((tickCounter - lastHopAtTick) / 20).append(" 秒前");
        }
        if (!hopQueue.isEmpty()) {
            sb.append('\n').append("待跳维（").append(hopQueue.size()).append(" 队）：")
                    .append(hopQueue.describe(tickCounter));
        }
        if (running) {
            List<RelayTeamState> teams = RelayBridge.snapshot();
            sb.append('\n').append("队伍（").append(teams.size()).append("）：");
            for (RelayTeamState team : teams) {
                ServerPlayer runner = team.hasRunner() ? team.member(team.runnerId) : null;
                sb.append('\n').append("  #").append(team.teamIndex + 1).append(' ').append(team.teamName)
                        .append("：接力者=").append(runner == null ? "无/等待" : runner.getScoreboardName())
                        .append("，维度=").append(describeDim(team.teamIndex))
                        .append("，成员 ").append(team.members.size()).append(" 人");
            }
        }
        return sb.toString();
    }

    /** {@code /gameplay dims}：每队当前维度的 id + 名称。 */
    public String dims() {
        if (!RelayBridge.isAvailable()) {
            return "未安装 relay-survival。";
        }
        StringBuilder sb = new StringBuilder("各队分配维度：");
        if (RelayBridge.isRunning()) {
            for (RelayTeamState team : RelayBridge.snapshot()) {
                sb.append('\n').append("  #").append(team.teamIndex + 1).append(' ').append(team.teamName)
                        .append(" -> ").append(describeDim(team.teamIndex));
            }
        } else {
            sb.append("（relay 未运行）").append('\n').append("  ").append(describeAssignment());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------
    // 状态工具
    // ------------------------------------------------------------------------------------

    private String describeSoloTimers(boolean running) {
        GameplayConfig config = GameplayManagerAccess.config();
        if (!config.relay.soloTurnTimer) {
            return "关闭";
        }
        if (!running) {
            return "开启（未运行）";
        }
        StringBuilder sb = new StringBuilder("开启");
        boolean anySolo = false;
        for (RelayTeamState team : RelayBridge.snapshot()) {
            if (team.orderSize != 1 || !team.isRunning()) continue;
            anySolo = true;
            SoloTurnClock clock = soloClocks.get(team.teamIndex);
            sb.append(" · #").append(team.teamIndex + 1).append(" 剩余 ")
                    .append(clock == null ? "?" : SoloClockStep.secondsLeft(clock.remainingTicks())).append(" 秒");
        }
        if (!anySolo) {
            sb.append("（当前没有单人队）");
        }
        return sb.toString();
    }

    private String describeDim(int teamIndex) {
        Integer id = assignedDim.get(teamIndex);
        BlockPos spawn = assignedSpawn.get(teamIndex);
        String current = id == null ? "未分配" : GameplaySupport.dimensionLabel(id)
                + (spawn == null ? "" : "，落点 " + GameplaySupport.format(spawn));
        Integer next = warmups.id(teamIndex);
        if (next == null) return current;
        DimensionManager manager = InfinityMod.manager();
        String state = manager == null || manager.warmupFailed(next) ? "失败"
                : warmups.isWaiting(teamIndex) ? "等待换维"
                : manager.warmupReady(next) ? "就绪" : "准备中";
        return current + " → #" + next + "（" + state + "）";
    }

    private String describeAssignment() {
        if (assignedDim.isEmpty()) {
            return "无";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : assignedDim.entrySet()) {
            parts.add("#" + (entry.getKey() + 1) + " -> " + GameplaySupport.dimensionLabel(entry.getValue()));
        }
        return String.join("；", parts);
    }

    private static int totalPlayers(List<RelayTeamState> teams) {
        int sum = 0;
        for (RelayTeamState team : teams) {
            sum += Math.max(0, team.orderSize);
        }
        return sum;
    }

    private int syncSoloResetTicks(List<RelayTeamState> teams, int selfTeamIndex, int fullTicks, int totalPlayers) {
        if (totalPlayers < 2) {
            return fullTicks;
        }
        RelayTeamState peer = findSyncPeerTeam(teams, selfTeamIndex, fullTicks);
        if (peer != null && peer.remainingTicks > 0 && peer.turnTotalTicks > 0
                && Math.abs(peer.turnTotalTicks - fullTicks) <= 20
                && peer.remainingTicks >= fullTicks - 20 && peer.remainingTicks <= fullTicks) {
            return peer.remainingTicks;
        }
        return fullTicks;
    }

    private static RelayTeamState findSyncPeerTeam(List<RelayTeamState> teams, int selfTeamIndex, int fullTicks) {
        for (RelayTeamState peer : teams) {
            if (peer.teamIndex == selfTeamIndex || !peer.isRunning()) {
                continue;
            }
            if (peer.orderSize > 1 && peer.remainingTicks > 0
                    && (peer.turnTotalTicks <= 0 || Math.abs(peer.turnTotalTicks - fullTicks) <= 20)) {
                return peer;
            }
        }
        return null;
    }

    private static RelayTeamState findPlayerTeam(List<RelayTeamState> teams, UUID playerId) {
        if (playerId == null) {
            return null;
        }
        for (RelayTeamState team : teams) {
            if (team.order.contains(playerId) || team.member(playerId) != null) {
                return team;
            }
        }
        return null;
    }

    private static RelayTeamState resolveTeam(List<RelayTeamState> teams, String query) {
        List<Integer> indices = new ArrayList<>(teams.size());
        List<String> names = new ArrayList<>(teams.size());
        for (RelayTeamState team : teams) {
            indices.add(team.teamIndex);
            names.add(team.teamName);
        }
        int pos = RelayHopScheduler.findTeamByQuery(indices, names, query);
        return pos >= 0 && pos < teams.size() ? teams.get(pos) : null;
    }

    private static String formatTeamChoices(List<RelayTeamState> teams) {
        List<String> parts = new ArrayList<>(teams.size());
        for (RelayTeamState team : teams) {
            parts.add("#" + (team.teamIndex + 1) + "/" + team.teamName);
        }
        return String.join(", ", parts);
    }

    private static RelayTeamState findTeam(List<RelayTeamState> teams, int teamIndex) {
        for (RelayTeamState team : teams) {
            if (team.teamIndex == teamIndex) {
                return team;
            }
        }
        return null;
    }

    private void pruneStale(List<RelayTeamState> teams) {
        // Normal ticks have an unchanged roster. No cross-product scan or writes needed.
        int unchanged = 0;
        for (RelayTeamState team : teams) {
            if (!team.isRunning()) continue;
            if (teamRuntimes.get(team.teamIndex) != team.runtime) {
                unchanged = -1;
                break;
            }
            unchanged++;
        }
        if (unchanged == teamRuntimes.size()) return;
        // Even a stop/start within one server tick creates new RelayRuntime instances.
        for (var iterator = teamRuntimes.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            int index = entry.getKey();
            RelayTeamState team = findTeam(teams, index);
            if (team != null && team.isRunning() && team.runtime == entry.getValue()) continue;
            releaseDestination(index);
            hopQueue.onHopFailed(index);
            lastRunner.remove(index);
            assignedDim.remove(index);
            assignedSpawn.remove(index);
            recentDims.remove(index);
            lastHopTick.remove(index);
            firstHopDone.remove(index);
            watchdogHopped.remove(index);
            soloClocks.remove(index);
            soloLastShown.remove(index);
            lastOrderSize.remove(index);
            soloSwitchUsedInTurn.remove(index);
            abnormalSwitchTracker.consumeAbnormalSwitch(index);
            abnormalSwitchTracker.consumeOrderShrinkToSolo(index);
            iterator.remove();
        }
        for (RelayTeamState team : teams) {
            if (team.isRunning()) teamRuntimes.put(team.teamIndex, team.runtime);
        }
    }

    private void resetState(String reason) {
        lastHopTick.clear();
        for (int index : teamRuntimes.keySet()) releaseDestination(index);
        teamRuntimes.clear();
        if (active || !assignedDim.isEmpty() || !lastRunner.isEmpty()) {
            LOG.info("[gameplay] 换维状态复位（{}）：此前分配 {}", reason, describeAssignment());
        }
        active = false;
        relayWasRunning = false;
        lastRunner.clear();
        assignedDim.clear();
        assignedSpawn.clear();
        recentDims.clear();
        firstHopDone.clear();
        hopQueue.clear();
        watchdogHopped.clear();
        clearSoloDisplays();
        soloClocks.clear();
        soloLastShown.clear();
        lastOrderSize.clear();
        soloSwitchUsedInTurn.clear();
        abnormalSwitchTracker.clear();
        lastHopAtTick = -1;
        hopEpoch = 0;
    }

    private void clearSoloDisplays() {
        for (int index : soloClocks.keySet()) RelayBridge.publishSoloTimer(index, 0, 0, false, null);
    }

    /** 避免 RelayDimensionManager 直接依赖 GameplayManager（保持类加载简单）。 */
    private static final class GameplayManagerAccess {
        private GameplayManagerAccess() {}

        static GameplayConfig config() {
            return net.jhjack.gameplay.GameplayManager.get().config();
        }
    }
}
