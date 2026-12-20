package net.jhjack.gameplay.relay;

import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * 接力队伍的一次性快照（纯数据，<b>不引用任何 relay-survival 类型</b>）。
 *
 * <p>为什么要这个 DTO：{@link RelayBridge} 是唯一允许 import {@code com.jhjack.relay.*} 的类，
 * 其余代码（{@link RelayDimensionManager}、{@link RelayHop}）只吃这个快照。这样即使服务器没装
 * relay-survival，这些类也不会因为字段/方法签名解析不到 relay 类而抛 {@code NoClassDefFoundError}。
 */
public final class RelayTeamState {

    /** relay 内部的队伍序号（0 开始；竞速模式 0..3）。 */
    public final int teamIndex;

    /** 队伍显示名（classic 模式通常是队名/玩家名，challenge 是 red/blue/…）。 */
    public final String teamName;

    /** 当前接力者 UUID；等待/倒计时期可能为 {@code null}。 */
    public final UUID runnerId;

    /** 该 runtime 自己是否处于运行态。 */
    public final boolean running;

    /** 该 runtime 是否处于「等待掉线接力者回来」的冻结期（relay 的 {@code Phase.WAITING}）。 */
    public final boolean waiting;

    /** 在线成员（含接力者与旁观队友）。 */
    public final List<ServerPlayer> members;

    /** 接力顺序（UUID 列表，只用于展示/日志）。 */
    public final List<UUID> order;

    /** 接力顺序里的人数（{@code order.size()}）：1 = 单人队，relay 自己不计时，由我们接管回合。 */
    public final int orderSize;

    public final String phase;

    /** 本回合当前剩余 tick；无法获取时为 -1。 */
    public final int remainingTicks;

    /** 本回合总时长 tick；无法获取时为 -1。 */
    public final int turnTotalTicks;
    final int startCountdownSeconds;
    /** Identity only, for a stop/restart inside one server tick. No static reference to Relay. */
    final Object runtime;

    public RelayTeamState(int teamIndex, String teamName, UUID runnerId, boolean running, boolean waiting,
            List<ServerPlayer> members, List<UUID> order) {
        this(teamIndex, teamName, runnerId, running, waiting, members, order,
                waiting ? "WAITING" : running ? "RUNNING" : "IDLE", -1, -1);
    }

    RelayTeamState(int teamIndex, String teamName, UUID runnerId, boolean running, boolean waiting,
            List<ServerPlayer> members, List<UUID> order, String phase) {
        this(teamIndex, teamName, runnerId, running, waiting, members, order, phase, -1, -1);
    }

    public RelayTeamState(int teamIndex, String teamName, UUID runnerId, boolean running, boolean waiting,
            List<ServerPlayer> members, List<UUID> order, String phase,
            int remainingTicks, int turnTotalTicks) {
        this(teamIndex, teamName, runnerId, running, waiting, members, order, phase, remainingTicks,
                turnTotalTicks, 0, null);
    }

    RelayTeamState(int teamIndex, String teamName, UUID runnerId, boolean running, boolean waiting,
            List<ServerPlayer> members, List<UUID> order, String phase,
            int remainingTicks, int turnTotalTicks, int startCountdownSeconds, Object runtime) {
        this.startCountdownSeconds = startCountdownSeconds;
        this.runtime = runtime;
        this.phase = phase;
        this.teamIndex = teamIndex;
        this.teamName = teamName == null ? ("team" + teamIndex) : teamName;
        this.runnerId = runnerId;
        this.running = running;
        this.waiting = waiting;
        this.members = members == null ? List.of() : List.copyOf(members);
        this.order = order == null ? List.of() : List.copyOf(order);
        this.orderSize = this.order.size();
        this.remainingTicks = remainingTicks;
        this.turnTotalTicks = turnTotalTicks;
    }

    /** 是否是单人队（relay 对 {@code order.size()<=1} 不做回合计时）。 */
    public boolean isSolo() {
        return orderSize <= 1;
    }

    /** 该 runtime 自己是否处于运行态（relay 的 {@code RelayRuntime#isRunning()}）。 */
    public boolean isRunning() {
        return running;
    }

    /** 该 runtime 是否在等待掉线接力者（relay 的 {@code Phase.WAITING}）。 */
    public boolean isWaiting() {
        return waiting;
    }

    /** 按 UUID 找在线成员；找不到返回 {@code null}（玩家可能刚掉线）。 */
    public ServerPlayer member(UUID id) {
        for (ServerPlayer player : members) {
            if (player.getUUID().equals(id)) {
                return player;
            }
        }
        return null;
    }

    public boolean hasRunner() {
        return runnerId != null && member(runnerId) != null;
    }

    @Override
    public String toString() {
        return "RelayTeamState[" + teamIndex + " " + teamName + " runner=" + runnerId
                + " members=" + members.size() + "]";
    }
}
