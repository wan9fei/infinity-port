package net.jhjack.gameplay.relay.vote;

/**
 * {@code /relay vote} 的<b>纯决策函数</b>（0.9.26）：票数阈值、单队阈值上限、跳维冷却。
 *
 * <p>同样不引用任何 Minecraft / relay-survival 类型，由 {@code VoteSkipPolicyTest} 直接覆盖。
 * 命令层只把这些函数的返回值拼成聊天文字/排队动作，不再自己算数字。
 */
public final class VoteSkipPolicy {

    private VoteSkipPolicy() {}

    /**
     * 配置的「每队至少几票」的有效值：至少 1 票。
     *
     * <p>语义上「所有队伍都至少有 1 名在线队员投票」是硬要求，因此配置写 0/负数时不能退化成
     * 「0 票即同意」，一律按 1 处理。
     */
    public static int effectiveVotesPerTeam(int configured) {
        return Math.max(1, configured);
    }

    /**
     * 某队在线 {@code onlineMembers} 人时，实际需要的票数。
     *
     * <p>{@code min(配置阈值, 在线人数)}：配置要 2 票、但该队只有 1 人在线时，不可能凑出 2 票，
     * 若按字面阈值会让投票永远无法通过；这里取「该队全体在线成员都投」即满足。
     * 没有在线成员的队伍返回配置阈值，但 {@link VoteTally} 会把它判为
     * {@code offlineBlocked}，整体投票依旧无法通过。
     */
    public static int requiredVotes(int configured, int onlineMembers) {
        int need = effectiveVotesPerTeam(configured);
        if (onlineMembers <= 0) {
            return need;
        }
        return Math.min(need, onlineMembers);
    }

    /** 冷却秒数 → tick 数（20 tick/秒）；负数按 0 处理。 */
    public static long cooldownTicks(int cooldownSeconds) {
        return (long) Math.max(0, cooldownSeconds) * 20L;
    }

    /** 冷却是否仍生效（{@code nowTick < cooldownUntilTick} 表示还在冷却里）。 */
    public static boolean cooldownActive(long nowTick, long cooldownUntilTick) {
        return nowTick < cooldownUntilTick;
    }

    /** 冷却剩余秒数（向上取整，方便聊天提示；已结束返回 0）。 */
    public static int remainingCooldownSeconds(long nowTick, long cooldownUntilTick) {
        long left = cooldownUntilTick - nowTick;
        if (left <= 0) {
            return 0;
        }
        return (int) ((left + 19L) / 20L);
    }
}
