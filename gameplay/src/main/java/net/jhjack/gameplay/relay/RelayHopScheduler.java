package net.jhjack.gameplay.relay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 换维排队的<b>纯逻辑</b>（不引用任何 Minecraft / relay-survival 类型），由
 * {@link RelayDimensionManager} 在服务器线程使用，单测直接调它。
 *
 * <p>0.9.18 之前，{@link RelayDimensionManager#detectHandovers} 用「距上次跳维不足
 * {@code relay.hopMinIntervalSeconds} 就 {@code continue}」的方式节流：交接事件被消费掉
 * （{@code lastRunner} 已更新）却没有排队跳维，之后不会补检测——这次交接就<b>永久</b>漏掉换维。
 * 手动 {@code /relay skip} 连发（间隔 &lt; 30 秒）必然命中，正常 5 分钟回合不会命中。
 *
 * <p>本类把「什么时候该跳维」抽成可测的调度表：
 *
 * <ul>
 *   <li><b>Bingo 模式不节流</b>（{@link #minIntervalTicks}）：Bingo 每回合换新维度是硬规则，
 *       {@code hopMinIntervalSeconds} 在 Bingo 下直接视为 0，预热交接按当前 tick 排队；</li>
 *   <li><b>非 Bingo 模式节流改为延后、不丢弃</b>（{@link #handoverDueTick}）：到期 tick =
 *       {@code max(now + hopDelayTicks, lastHopTick + minIntervalTicks)}，到点由 tick 循环自动执行，
 *       即使期间没有新交接；</li>
 *   <li><b>缺接力者不丢任务</b>（{@link #onRunnerMissing}）：排队到期时若接力者短暂离线
 *       （relay 的 COUNTDOWN/WAITING 窗口），保留任务并每 {@link #MISSING_RUNNER_RETRY_TICKS}
 *       tick 重试，直到拿到在线接力者（队伍消失或对局结束才由调用方清理）；</li>
 *   <li><b>watchdog 立即跳维</b>用 {@link #queueNow}：到期 tick = 当前 tick，不被别的队伍
 *       排队的延迟拖住。</li>
 * </ul>
 *
 * <p>线程：只在服务器线程访问（{@code END_SERVER_TICK} 与命令线程，沿用 0.3.0 起的约定）。
 */
final class RelayHopScheduler {
    static final int NATURAL_WARMUP_TICKS = 60 * 20;
    static final int COMMAND_COUNTDOWN_TICKS = 5 * 20;
    private static final int START_WARMUP_SECONDS = 5;
    static final int READY_TIMEOUT_TICKS = 30 * 20;

    /** 排队到期但暂时没有在线接力者时的重试间隔（tick）。 */
    static final int MISSING_RUNNER_RETRY_TICKS = 20;

    /** 触发本次跳维的原因（决定单人队回合计时是否需要重置）。 */
    enum HopReason {
        /** 开局首个接力者出场（hopOnStart=true）。 */
        START,
        /** 多人队正常回合结束 / 轮换交接。 */
        HANDOVER,
        /** 单人队倒计时归零自动轮转维度。 */
        SOLO_TIMER,
        /** 主模组性能守护隔离旧维度。 */
        WATCHDOG,
        /** {@code /relay vote} 全票通过跳过当前维度。 */
        VOTE,
        /** {@code /relay switch} 或 {@code /gameplay switch}。 */
        SWITCH,
        /** {@code /gameplay hop} 管理员立即切维。 */
        MANUAL
    }

    /** 同一队再次交接、但还排着队时的合并策略：保留<b>更早</b>的到期 tick（交接延迟内合并成一次跳维）。 */
    private final Map<Integer, Pending> pending = new LinkedHashMap<>();

    private static final class Pending {
        int dueTick;
        int pausedAt = -1;
        boolean missingRunnerLogged;
        HopReason reason;

        Pending(int dueTick, HopReason reason) {
            this.dueTick = dueTick;
            this.reason = reason == null ? HopReason.HANDOVER : reason;
        }
    }

    // ------------------------------------------------------------------------------------
    // 纯决策（单测直接调用）
    // ------------------------------------------------------------------------------------

    /**
     * 该模式下是否启用换维节流。
     *
     * <p>Bingo 回合结束/交接必须换新维度（硬规则），因此 Bingo 下恒为 {@code false}；
     * 只有非 Bingo 模式（{@code relay.bingoOnly=false} 才可能接管）才保留 0.9.11 的性能节流。
     */
    static boolean throttleEnabled(int hopMinIntervalSeconds, boolean bingo) {
        return !bingo && hopMinIntervalSeconds > 0;
    }

    /** 有效的最小换维间隔（tick）；Bingo 或配置为 0 时返回 0 = 不节流。 */
    static int minIntervalTicks(int hopMinIntervalSeconds, boolean bingo) {
        return throttleEnabled(hopMinIntervalSeconds, bingo)
                ? Math.max(0, hopMinIntervalSeconds) * 20
                : 0;
    }

    /**
     * 一次交接（接力者变化）对应的跳维到期 tick。
     *
     * @param nowTick          当前服务端 tick
     * @param hopDelayTicks    交接后延迟（给 relay 自己的交接传送让路）
     * @param lastHopTick      该队上一次成功跳维的 tick；从未跳过为 {@code null}
     * @param minIntervalTicks 有效节流间隔（{@link #minIntervalTicks} 的结果，0 = 不节流）
     * @param first            是否是该队首个接力者
     * @param hopOnStart       首个接力者是否立即换维
     * @return 到期 tick（{@code >= nowTick}）；{@code -1} = 按配置本次交接不跳维（仅首个接力者 +
     *         {@code hopOnStart=false}）
     */
    static int handoverDueTick(int nowTick, int hopDelayTicks, Integer lastHopTick, int minIntervalTicks,
            boolean first, boolean hopOnStart) {
        if (first && !hopOnStart) {
            return -1;
        }
        int due = nowTick + Math.max(0, hopDelayTicks);
        if (minIntervalTicks > 0 && lastHopTick != null) {
            int earliestByThrottle = lastHopTick + minIntervalTicks;
            if (earliestByThrottle > due) {
                due = earliestByThrottle;
            }
        }
        return due;
    }

    /**
     * 排到期的队伍现在能不能真的传送。
     *
     * <p>没有在线接力者（离线/等待期）或 relay 正处于该队的 WAITING 冻结期时先缓一缓：
     * 任务保留在队列里（{@link #onRunnerMissing} 会把它改到下一个重试 tick），
     * 不会像 0.9.17 那样直接丢掉。
     */
    static boolean canExecuteNow(boolean hasRunner, boolean teamWaiting) {
        return hasRunner && !teamWaiting;
    }

    /**
     * 跳维完成后，是否应该把单人队倒计时重置为满额 {@code soloTurnSeconds}（例如 5 分钟）。
     *
     * <ul>
     *   <li>{@link HopReason#SOLO_TIMER} / {@link HopReason#HANDOVER}：回合正常结束 → 重置；</li>
     *   <li>{@link HopReason#VOTE}：仅当全服接力总人数 {@code <= 1}（纯单人游玩）时才重置；
     *       只要有 2 人或以上在游戏（哪怕当前队伍是单人队），{@code /relay vote} 不得重置计时；</li>
     *   <li>{@link HopReason#START}：开局 {@code hopDelayTicks} 期间若单人计时已经开始走表，不回滚重置；</li>
     *   <li>{@link HopReason#WATCHDOG} / {@link HopReason#MANUAL}：纯切维，不重置回合计时。</li>
     * </ul>
     */
    static boolean shouldResetSoloTimerOnHop(HopReason reason, int totalPlayers, boolean alreadyRunningSolo) {
        if (reason == null) {
            return false;
        }
        return switch (reason) {
            case SOLO_TIMER, HANDOVER -> true;
            case VOTE -> totalPlayers <= 1;
            case START -> !alreadyRunningSolo;
            case WATCHDOG, MANUAL, SWITCH -> false;
        };
    }

    /**
     * 单人队首次出现或从多人队缩编为单人队时，计算单人计时器的初始剩余 tick。
     *
     * <ul>
     *   <li>2 人队 {@code remove} 1 名成员缩成单人队时，直接继承移除前的剩余 tick，不重置为满额 5 分钟；</li>
     *   <li>多人在局中（{@code totalPlayers >= 2}）新建单人计时且同周期对端队伍已在走表时，
     *       直接对齐对端剩余 tick，保证两队交接误差保持在 1 秒以内；</li>
     *   <li>否则使用满额 {@code fullTicks}。</li>
     * </ul>
     */
    static int initialSoloTicks(int fullTicks, Integer shrinkRemainingTicks, int teamRemainingTicks,
            boolean shrankFromMulti, Integer peerRemainingTicks, int peerTurnTotalTicks, int totalPlayers) {
        int clampedFull = Math.max(1, fullTicks);
        if (shrinkRemainingTicks != null && shrinkRemainingTicks > 0) {
            return shrinkRemainingTicks;
        }
        if (shrankFromMulti && teamRemainingTicks > 0) {
            return teamRemainingTicks;
        }
        if (totalPlayers >= 2 && peerRemainingTicks != null && peerRemainingTicks > 0
                && peerTurnTotalTicks > 0 && Math.abs(peerTurnTotalTicks - clampedFull) <= 20) {
            return peerRemainingTicks;
        }
        return clampedFull;
    }

    /**
     * 按命令参数（队伍序号 {@code 1..N}、颜色别名或队伍名）匹配队伍列表中的下标；
     * 找不到或参数为空返回 {@code -1}。
     */
    static int findTeamByQuery(List<Integer> teamIndices, List<String> teamNames, String query) {
        if (teamIndices == null || teamNames == null || query == null) {
            return -1;
        }
        String raw = query.trim();
        if (raw.isEmpty()) {
            return -1;
        }
        String lower = raw.toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < teamNames.size(); i++) {
            String name = teamNames.get(i);
            if (name != null && name.equalsIgnoreCase(raw)) {
                return i;
            }
        }
        String normalizedQuery = normalizeTeamAlias(lower);
        if (!normalizedQuery.isEmpty()) {
            for (int i = 0; i < teamNames.size(); i++) {
                String name = teamNames.get(i);
                if (name != null && normalizeTeamAlias(name.toLowerCase(java.util.Locale.ROOT)).equals(normalizedQuery)) {
                    return i;
                }
            }
        }
        String numStr = lower.startsWith("#") ? lower.substring(1) : lower;
        try {
            int oneBased = Integer.parseInt(numStr);
            if (oneBased >= 1 && oneBased <= teamIndices.size()) {
                return oneBased - 1;
            }
            for (int i = 0; i < teamIndices.size(); i++) {
                if (teamIndices.get(i) + 1 == oneBased) {
                    return i;
                }
            }
        } catch (NumberFormatException ignored) {
            // 不是数字序号，继续返回未找到。
        }
        return -1;
    }

    private static String normalizeTeamAlias(String lower) {
        String s = lower.endsWith("队") ? lower.substring(0, lower.length() - 1) : lower;
        if (s.endsWith(" team")) {
            s = s.substring(0, s.length() - " team".length()).trim();
        }
        return switch (s) {
            case "红", "red" -> "red";
            case "蓝", "blue" -> "blue";
            case "绿", "green" -> "green";
            case "黄", "yellow" -> "yellow";
            case "紫", "purple", "品红", "magenta" -> "purple";
            case "青", "aqua", "cyan" -> "aqua";
            case "橙", "金", "gold", "orange" -> "gold";
            case "白", "white" -> "white";
            default -> s;
        };
    }

    // ------------------------------------------------------------------------------------
    // 排队表（状态）
    // ------------------------------------------------------------------------------------

    /** 排队一次跳维；同一队已有更早的到期 tick 时保持更早的那个。 */
    void queue(int teamIndex, int dueTick) {
        queue(teamIndex, dueTick, HopReason.HANDOVER);
    }

    void queue(int teamIndex, int dueTick, HopReason reason) {
        Pending existing = pending.get(teamIndex);
        HopReason resolved = reason == null ? HopReason.HANDOVER : reason;
        if (existing == null) {
            pending.put(teamIndex, new Pending(dueTick, resolved));
        } else {
            // A handover during a command countdown uses that same destination and deadline.
            if (isCommand(existing.reason) || immediate(existing.reason)) return;
            if (dueTick < existing.dueTick) {
                existing.dueTick = dueTick;
                existing.reason = resolved;
            } else if (existing.dueTick == dueTick && resolved == HopReason.SOLO_TIMER) {
                existing.reason = resolved;
            }
        }
    }

    /** 立即跳维（watchdog / 单人队到点 / {@code /gameplay hop}）：本 tick 就会执行。 */
    void queueNow(int teamIndex, int nowTick) {
        queueNow(teamIndex, nowTick, HopReason.MANUAL);
    }

    void queueNow(int teamIndex, int nowTick, HopReason reason) {
        if (immediate(reason)) {
            pending.put(teamIndex, new Pending(nowTick, reason));
        } else {
            queue(teamIndex, nowTick, reason);
        }
    }

    static boolean isCommand(HopReason reason) {
        return reason == HopReason.VOTE || reason == HopReason.SWITCH;
    }

    static boolean immediate(HopReason reason) {
        return reason == HopReason.WATCHDOG || reason == HopReason.MANUAL;
    }

    /** Command countdowns cannot be restarted by repeats or cut short by a natural turn. */
    boolean queueCommand(int teamIndex, int nowTick, HopReason reason) {
        if (!isCommand(reason)) throw new IllegalArgumentException("Expected a delayed switch");
        if (!acceptsCommand(teamIndex)) return false;
        pending.put(teamIndex, new Pending(nowTick + COMMAND_COUNTDOWN_TICKS, reason));
        return true;
    }

    boolean acceptsCommand(int teamIndex) {
        HopReason current = reasonOf(teamIndex);
        return !isCommand(current) && !immediate(current);
    }

    int remaining(int teamIndex, int nowTick) {
        Pending entry = pending.get(teamIndex);
        return entry == null ? Integer.MAX_VALUE : entry.dueTick - nowTick;
    }

    void pause(int teamIndex, int nowTick) {
        Pending entry = pending.get(teamIndex);
        if (entry == null || immediate(entry.reason) || entry.pausedAt == nowTick) return;
        // Freeze the countdown and the ready timeout. An already overdue entry must also
        // skip the runner-missing retry path or reconnecting would replay the last second.
        entry.pausedAt = nowTick;
        entry.dueTick++;
    }

    /** A speculative warmup never authorizes a hop. Only an actual event puts it in pending. */
    static boolean forecast(int orderSize, int turnTicks, int soloTicks, int startSeconds, boolean hopOnStart) {
        if (startSeconds > 0) return hopOnStart && startSeconds <= START_WARMUP_SECONDS;
        int left = orderSize > 1 ? turnTicks : soloTicks;
        return orderSize > 0 && left > 0 && left <= NATURAL_WARMUP_TICKS;
    }

    static boolean preparePending(HopReason reason, int left) {
        if (reason == null || immediate(reason)) return false;
        return left <= (isCommand(reason) ? COMMAND_COUNTDOWN_TICKS : NATURAL_WARMUP_TICKS);
    }

    /** Disabling an automatic trigger must not cancel a vote, explicit switch or emergency. */
    static boolean disabled(HopReason reason, boolean hopOnStart, boolean soloTimer, int orderSize) {
        return (reason == HopReason.START && !hopOnStart)
                || (reason == HopReason.SOLO_TIMER && (!soloTimer || orderSize != 1));
    }

    enum Destination { WAIT, READY, FAILED, TIMEOUT }

    static Destination destination(int remainingTicks, boolean ready, boolean failed) {
        if (remainingTicks > 0) return Destination.WAIT;
        if (failed) return Destination.FAILED;
        if (ready) return Destination.READY;
        return remainingTicks <= -READY_TIMEOUT_TICKS ? Destination.TIMEOUT : Destination.WAIT;
    }

    /** 查看当前排队的跳维原因；不存在返回 {@code null}。 */
    HopReason reasonOf(int teamIndex) {
        Pending entry = pending.get(teamIndex);
        return entry == null ? null : entry.reason;
    }

    /** 到期（{@code dueTick <= nowTick}）的队伍，按 teamIndex 升序；<b>不会</b>从队列移除。 */
    List<Integer> dueTeams(int nowTick) {
        if (pending.isEmpty()) {
            return List.of();
        }
        List<Integer> due = new ArrayList<>();
        for (Map.Entry<Integer, Pending> entry : pending.entrySet()) {
            if (entry.getValue().dueTick <= nowTick && entry.getValue().pausedAt != nowTick) {
                due.add(entry.getKey());
            }
        }
        due.sort(Integer::compareTo);
        return due;
    }

    /** 跳维成功：移除排队项。 */
    void onHopped(int teamIndex) {
        pending.remove(teamIndex);
    }

    /**
     * 到期但暂时不能传送（无在线接力者 / relay 等待期）：<b>保留</b>排队项，改到
     * {@code nowTick + MISSING_RUNNER_RETRY_TICKS} 重试。
     *
     * @return 新的到期 tick
     */
    int onRunnerMissing(int teamIndex, int nowTick) {
        Pending entry = pending.get(teamIndex);
        if (entry == null) {
            return -1;
        }
        entry.dueTick = nowTick + MISSING_RUNNER_RETRY_TICKS;
        return entry.dueTick;
    }

    /**
     * 记录「缺接力者」日志是否已经打过一次（避免每 20 tick 刷屏）。
     *
     * @return {@code true} = 第一次（调用方打 info 日志）；{@code false} = 已经打过（调用方打 debug）
     */
    boolean markMissingRunnerLogged(int teamIndex) {
        Pending entry = pending.get(teamIndex);
        if (entry == null || entry.missingRunnerLogged) {
            return false;
        }
        entry.missingRunnerLogged = true;
        return true;
    }

    /** 跳维失败（{@code RelayHop.Result == null}）：移除排队项，由调用方记 error。 */
    void onHopFailed(int teamIndex) {
        pending.remove(teamIndex);
    }

    boolean contains(int teamIndex) {
        return pending.containsKey(teamIndex);
    }

    boolean isEmpty() {
        return pending.isEmpty();
    }

    int size() {
        return pending.size();
    }

    /** 最近一个到期 tick；没有排队项时返回 -1（{@code /gameplay status} 展示用）。 */
    int nextDueTick() {
        int min = -1;
        for (Pending entry : pending.values()) {
            if (min < 0 || entry.dueTick < min) {
                min = entry.dueTick;
            }
        }
        return min;
    }

    /** 队伍消失（对局结束/退出）时清理对应排队项；没有队伍可跳的不再保留。 */
    void retainTeams(Set<Integer> alive) {
        pending.keySet().removeIf(index -> !alive.contains(index));
    }

    void clear() {
        pending.clear();
    }

    /** {@code /gameplay status} 的人类可读排队摘要。 */
    String describe(int nowTick) {
        if (pending.isEmpty()) {
            return "无";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Pending> entry : pending.entrySet()) {
            if (sb.length() > 0) {
                sb.append("；");
            }
            int wait = Math.max(0, entry.getValue().dueTick - nowTick);
            sb.append('#').append(entry.getKey() + 1).append(' ').append(entry.getValue().reason)
                    .append(' ').append(wait).append(" tick 后");
        }
        return sb.toString();
    }
}
