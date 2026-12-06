package net.jhjack.gameplay.relay;

/**
 * {@code /relay switch} 单独切维的纯规则判断（#2）。
 *
 * <p>当场上活跃接力队伍数 &gt; 2 时，给每队每轮（两次正常换棒之间）一次不经全队投票的单独切维机会；
 * 非正常切换（{@code skip/back/remove}）与 {@code /relay vote} 不重置该额度。
 */
public final class RelaySoloSwitchPolicy {

    /** 最少需要 3 支队伍才开放 {@code /relay switch}（即 &gt; 2 队）。 */
    public static final int MIN_TEAMS_FOR_SOLO_SWITCH = 3;

    private RelaySoloSwitchPolicy() {}

    /** 当前活跃队伍数是否满足「多于 2 队」。 */
    public static boolean isTeamCountEligible(int teamCount) {
        return teamCount >= MIN_TEAMS_FOR_SOLO_SWITCH;
    }
}
