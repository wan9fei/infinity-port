package net.jhjack.gameplay.relay.vote;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /relay vote} 的<b>纯投票聚合逻辑</b>（0.9.26）。
 *
 * <p><b>为什么单独抽出来</b>：投票规则涉及「每队在线成员」「每队票数阈值」「全员通过」「哪些票在
 * 回合/换维/掉线后失效」等判断，如果写在命令回调里就只能靠 dev 服手工验证。这里完全不引用
 * Minecraft / relay-survival 类型（只有 {@code java.util} + {@link UUID}），由
 * {@code VoteTallyTest} 直接覆盖，命令层与 tick 层只负责把 relay 快照转换成 {@link TeamInfo}。
 *
 * <p><b>投票归属语义</b>：一张票记录的是「玩家 UUID → 投票时所在队伍」，但<b>计票时永远以
 * 「快照里该玩家当前是否在线、以及在哪支队伍的 onlineMembers 里」为准</b>（{@link #evaluate}）。
 * 这样玩家掉线、换队、被移出队伍时，旧票不会继续给原队伍凑数；{@link #prune} 则负责把这类
 * 失效票真正删掉，避免长期占用内存。
 *
 * <p><b>通过条件</b>（{@link #evaluate}）：
 * <ol>
 *   <li>至少有一支队伍（空队伍列表 = 不在对局中，永远不通过）；</li>
 *   <li>每支队伍都有至少 1 名在线成员（没有在线队员的队伍不可能同意，因此整体无法通过）；</li>
 *   <li>每支队伍的在线成员里，至少有 {@code required} 人投了票。
 *       {@code required = min(配置的 voteSkipVotesPerTeam, 该队在线人数)}，
 *       即「配置要 2 票但该队只有 1 人在线」时，该队 1 票即满足（见 {@link VoteSkipPolicy#requiredVotes}）。</li>
 * </ol>
 *
 * <p>线程：只在 Minecraft 服务器线程（tick / 命令回调）访问，与 {@code RelayDimensionManager}
 * 的约定一致，因此不做同步。
 */
public final class VoteTally {

    /** 一支参战队伍在某一时刻的在线成员快照（纯数据；成员 UUID 自动去重、保持顺序）。 */
    public record TeamInfo(int teamIndex, String teamName, List<UUID> onlineMembers) {

        public TeamInfo {
            teamName = teamName == null ? ("team" + teamIndex) : teamName;
            // 防御脏数据：onlineMembers 里若同一个 UUID 出现两次，只算一人。
            onlineMembers = onlineMembers == null
                    ? List.of()
                    : List.copyOf(new LinkedHashSet<>(onlineMembers));
        }

        /** 在线成员人数。 */
        public int onlineCount() {
            return onlineMembers.size();
        }
    }

    /** 单队计票结果。 */
    public record TeamResult(int teamIndex, String teamName, int onlineMembers, int votes, int required,
            boolean satisfied, boolean offlineBlocked) {

        /** {@code 票数/阈值}，例如 {@code "1/1"}。 */
        public String votesText() {
            return votes + "/" + required;
        }
    }

    /** 一次全体聚合结果。 */
    public record Evaluation(List<TeamResult> teams, boolean passed, int satisfiedTeams, int totalTeams,
            int totalVotes, int requiredPerTeam) {

        public Evaluation {
            teams = teams == null ? List.of() : List.copyOf(teams);
        }

        /** 是否存在「有在线成员但票不够」的队伍。 */
        public boolean hasUnsatisfiedTeams() {
            return satisfiedTeams < totalTeams;
        }

        /** A single line for the voter and the other teams. */
        public String progressFor(int teamIndex) {
            StringBuilder text = new StringBuilder();
            for (TeamResult team : teams) {
                if (team.teamIndex() == teamIndex) {
                    text.append(team.teamName()).append(' ').append(team.votesText()).append(" 票 · ");
                    break;
                }
            }
            text.append(satisfiedTeams).append('/').append(totalTeams).append(" 队同意");
            List<String> offline = offlineTeamNames();
            if (!offline.isEmpty()) {
                text.append(" · 离线 ").append(String.join("、", offline));
            }
            return text.toString();
        }

        /** 没有任何在线成员、因此永远无法投票的队伍（队列里的队伍名）。 */
        public List<String> offlineTeamNames() {
            List<String> out = new ArrayList<>();
            for (TeamResult team : teams) {
                if (team.offlineBlocked()) {
                    out.add(team.teamName());
                }
            }
            return out;
        }

        /** 给聊天/日志用的一行中文摘要。 */
        public String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append(satisfiedTeams).append('/').append(totalTeams).append(" 支队伍已同意");
            sb.append("，共 ").append(totalVotes).append(" 票");
            List<String> offline = offlineTeamNames();
            if (!offline.isEmpty()) {
                sb.append("；以下队伍没有在线队员，无法通过：").append(String.join("、", offline));
            }
            return sb.toString();
        }
    }

    /** UUID → 投票时所在队伍。LinkedHashMap 只为日志/点击排序稳定，不参与正确性判断。 */
    private final Map<UUID, Integer> votes = new LinkedHashMap<>();

    // ------------------------------------------------------------------------------------
    // 投票动作
    // ------------------------------------------------------------------------------------

    /**
     * 记录一票。
     *
     * @return {@code true} = 新增了「该玩家投给该队伍」的票；{@code false} = 该玩家本来就已经投给同一队伍
     *         （调用方据此提示「你已经投过票了」）
     */
    public boolean cast(UUID player, int teamIndex) {
        if (player == null) {
            return false;
        }
        Integer previous = votes.put(player, teamIndex);
        return previous == null || previous.intValue() != teamIndex;
    }

    /** 撤回该玩家的票。@return 是否确实有一张票被撤回 */
    public boolean cancel(UUID player) {
        return player != null && votes.remove(player) != null;
    }

    /** 该玩家是否投过票（不校验是否还在线，调用方用 {@link #evaluate} 计票）。 */
    public boolean isVoted(UUID player) {
        return player != null && votes.containsKey(player);
    }

    /** 该玩家投票时所在的队伍；没投过返回 {@code null}。 */
    public Integer teamOf(UUID player) {
        return player == null ? null : votes.get(player);
    }

    /** 某队的投票记录数（按投票时的队伍归属统计；仅供展示/日志，判定以 {@link #evaluate} 为准）。 */
    public int votesInTeam(int teamIndex) {
        int count = 0;
        for (Integer team : votes.values()) {
            if (team != null && team.intValue() == teamIndex) {
                count++;
            }
        }
        return count;
    }

    /** 当前保存的票数。 */
    public int size() {
        return votes.size();
    }

    public boolean isEmpty() {
        return votes.isEmpty();
    }

    /** 清空所有票（对局结束、换回合、换维、队伍集合变化、投票通过后都会调用）。 */
    public void clear() {
        votes.clear();
    }

    // ------------------------------------------------------------------------------------
    // 回合/在线状态相关
    // ------------------------------------------------------------------------------------

    /**
     * 删除「投票者已经不在快照的在线成员里」的失效票（掉线 / 换队 / 被移出队伍）。
     *
     * <p>计票本身也会忽略这类票（{@link #evaluate} 只数在线成员），这里负责真正清掉，
     * 避免玩家反复掉线重连后留下一堆永远不会被清掉的旧票。
     *
     * @return 被删除的票数
     */
    public int prune(List<TeamInfo> teams) {
        if (votes.isEmpty()) {
            return 0;
        }
        Set<UUID> missing = new HashSet<>(votes.keySet());
        if (teams != null) {
            for (TeamInfo team : teams) {
                for (UUID member : team.onlineMembers()) {
                    if (missing.remove(member) && missing.isEmpty()) {
                        return 0;
                    }
                }
            }
        }
        missing.forEach(votes::remove);
        return missing.size();
    }

    /**
     * 全员计票。
     *
     * @param teams       当前 relay 快照转换出的在线队伍信息（空列表 = 不在对局中，不通过）
     * @param votesPerTeam 配置的 {@code relay.voteSkipVotesPerTeam}（&lt;=0 按 1 处理，见
     *                    {@link VoteSkipPolicy#effectiveVotesPerTeam}）
     */
    public Evaluation evaluate(List<TeamInfo> teams, int votesPerTeam) {
        List<TeamInfo> safeTeams = teams == null ? List.of() : teams;
        List<TeamResult> results = new ArrayList<>(safeTeams.size());
        int satisfied = 0;
        int totalVotes = 0;
        for (TeamInfo team : safeTeams) {
            int online = team.onlineCount();
            int required = VoteSkipPolicy.requiredVotes(votesPerTeam, online);
            int count = 0;
            for (UUID member : team.onlineMembers()) {
                if (isVoted(member)) {
                    count++;
                }
            }
            boolean offlineBlocked = online <= 0;
            boolean satisfiedTeam = !offlineBlocked && count >= required;
            if (satisfiedTeam) {
                satisfied++;
            }
            totalVotes += count;
            results.add(new TeamResult(team.teamIndex(), team.teamName(), online, count, required,
                    satisfiedTeam, offlineBlocked));
        }
        boolean passed = !safeTeams.isEmpty() && satisfied == safeTeams.size();
        return new Evaluation(results, passed, satisfied, safeTeams.size(), totalVotes,
                VoteSkipPolicy.effectiveVotesPerTeam(votesPerTeam));
    }

    // ------------------------------------------------------------------------------------
    // 纯工具（静态、无状态，单测直接调用）
    // ------------------------------------------------------------------------------------

    /** 找某玩家当前所在的队伍；不在任何队伍（旁观者/未分队/未在线）返回 {@code null}。 */
    public static TeamInfo findTeamOf(List<TeamInfo> teams, UUID player) {
        if (teams == null || player == null) {
            return null;
        }
        for (TeamInfo team : teams) {
            if (team.onlineMembers().contains(player)) {
                return team;
            }
        }
        return null;
    }
}
