package net.jhjack.gameplay.relay.vote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * {@link VoteTally} 的纯逻辑单测（不依赖 Minecraft / relay-survival / 真实服务器）。
 *
 * <p>覆盖 {@code /relay vote} 的关键规则：
 * <ul>
 *   <li>每队票数阈值（{@code relay.voteSkipVotesPerTeam}）与「在线人数不足时取在线人数」的封顶；</li>
 *   <li>「所有队伍都至少有 1 名在线队员投票」才算全票通过；无在线队员的队永远无法通过；</li>
 *   <li>清空时机（对局结束/换回合/跳维时 {@link VoteTally#clear()} 的效果）与掉线/换队的失效票；</li>
 *   <li>同一玩家重复投票只算一票，撤回后不再计数。</li>
 * </ul>
 */
class VoteTallyTest {

    private static UUID player(long id) {
        return new UUID(0L, id);
    }

    private static VoteTally.TeamInfo team(int index, String name, UUID... members) {
        return new VoteTally.TeamInfo(index, name, List.of(members));
    }

    @Test
    void pruneKeepsExactlyTheVotersPresentOnEitherRoster() {
        UUID[] players = {player(1), player(2), player(3), player(4)};
        for (int first = 0; first < 16; first++) {
            for (int second = 0; second < 16; second++) {
                var rosters = List.of(roster(0, first, players), roster(1, second, players));
                for (int voted = 0; voted < 16; voted++) {
                    VoteTally tally = new VoteTally();
                    for (int i = 0; i < players.length; i++) {
                        if ((voted & (1 << i)) != 0) tally.cast(players[i], i % 2);
                    }
                    int kept = voted & (first | second);
                    assertEquals(Integer.bitCount(voted ^ kept), tally.prune(rosters));
                    for (int i = 0; i < players.length; i++) {
                        assertEquals((kept & (1 << i)) != 0, tally.isVoted(players[i]));
                    }
                }
            }
        }
    }

    private static VoteTally.TeamInfo roster(int team, int mask, UUID[] players) {
        var members = new java.util.ArrayList<UUID>();
        for (int i = 0; i < players.length; i++) {
            if ((mask & (1 << i)) != 0) members.add(players[i]);
        }
        return new VoteTally.TeamInfo(team, "team" + team, members);
    }

    private static VoteTally.Evaluation evaluate(VoteTally tally, int votesPerTeam,
            VoteTally.TeamInfo... teams) {
        return tally.evaluate(List.of(teams), votesPerTeam);
    }

    // ------------------------------------------------------------------------------------
    // 1) 阈值 / 全票通过
    // ------------------------------------------------------------------------------------

    @Test
    void pendingVoteLineCombinesTeamProgressAndOfflineNotice() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        VoteTally.Evaluation eval = evaluate(tally, 2,
                team(0, "红队", player(1), player(2)), team(1, "蓝队"));
        assertEquals("红队 1/2 票 · 0/2 队同意 · 离线 蓝队", eval.progressFor(0));
    }

    @Test
    void allTeamsWithOneVotePassesWhenThresholdIsOne() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        VoteTally.Evaluation eval = evaluate(tally, 1,
                team(0, "红队", player(1), player(3)),
                team(1, "蓝队", player(2), player(4)));

        assertTrue(eval.passed(), "两队各 1 票（阈值 1）→ 全票通过");
        assertEquals(2, eval.satisfiedTeams());
        assertEquals(2, eval.totalTeams());
        assertEquals(2, eval.totalVotes());
        assertEquals(1, eval.requiredPerTeam());
        assertTrue(eval.teams().get(0).satisfied());
        assertTrue(eval.teams().get(1).satisfied());
        assertEquals("1/1", eval.teams().get(0).votesText());
    }

    @Test
    void oneTeamWithoutVoteDoesNotPass() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        VoteTally.Evaluation eval = evaluate(tally, 1,
                team(0, "红队", player(1), player(3)),
                team(1, "蓝队", player(2), player(4)));

        assertFalse(eval.passed(), "只有一队投票 → 不算全票通过");
        assertEquals(1, eval.satisfiedTeams());
        assertFalse(eval.teams().get(1).satisfied());
        assertEquals("0/1", eval.teams().get(1).votesText());
        assertTrue(eval.summary().contains("1/2"));
    }

    @Test
    void thresholdTwoRequiresTwoVotesPerTeam() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        VoteTally.Evaluation notYet = evaluate(tally, 2,
                team(0, "红队", player(1), player(3)),
                team(1, "蓝队", player(2), player(4)));
        assertFalse(notYet.passed(), "阈值 2 时每队只 1 票不通过");
        assertEquals(2, notYet.teams().get(0).required());
        assertEquals("1/2", notYet.teams().get(0).votesText());

        tally.cast(player(3), 0);
        tally.cast(player(4), 1);
        VoteTally.Evaluation passed = evaluate(tally, 2,
                team(0, "红队", player(1), player(3)),
                team(1, "蓝队", player(2), player(4)));
        assertTrue(passed.passed(), "每队 2 票（阈值 2）→ 通过");
        assertEquals(4, passed.totalVotes());
    }

    @Test
    void thresholdIsCappedByOnlineMemberCount() {
        // 配置 2 票，但蓝队只有 1 人在线：不可能凑 2 票，因此「该队全体在线成员都投」即满足（required=1）。
        VoteTally tally = new VoteTally();
        tally.cast(player(2), 1);
        VoteTally.Evaluation eval = evaluate(tally, 2, team(1, "蓝队", player(2)));
        assertEquals(2, eval.requiredPerTeam(), "阈值本身仍是 2");
        assertEquals(1, eval.teams().get(0).required(), "只有 1 人在线 → 该队实际只需要 1 票");
        assertTrue(eval.passed(), "该队唯一的在线队员投了票 → 通过");
    }

    @Test
    void thresholdLargerThanOnlineCountForOneTeamAmongSeveral() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        // 红队 3 人在线（阈值 2 → 需要 2 票，目前 1 票）→ 不通过
        VoteTally.Evaluation eval = evaluate(tally, 2,
                team(0, "红队", player(1), player(3), player(5)),
                team(1, "蓝队", player(2)));
        assertFalse(eval.passed());
        assertEquals(2, eval.teams().get(0).required());
        assertEquals(1, eval.teams().get(0).votes());
        assertEquals(1, eval.teams().get(1).required());
        assertTrue(eval.teams().get(1).satisfied());

        tally.cast(player(3), 0);
        assertTrue(evaluate(tally, 2,
                team(0, "红队", player(1), player(3), player(5)),
                team(1, "蓝队", player(2))).passed());
    }

    @Test
    void zeroOrNegativeConfiguredThresholdIsTreatedAsOne() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        VoteTally.Evaluation eval = evaluate(tally, 0, team(0, "红队", player(1), player(2)));
        assertTrue(eval.passed());
        assertEquals(1, eval.requiredPerTeam());
        assertTrue(evaluate(tally, -3, team(0, "红队", player(1))).passed());
    }

    // ------------------------------------------------------------------------------------
    // 2) 「所有队伍都至少有 1 名在线队员投票」：无在线队员的队伍会卡死
    // ------------------------------------------------------------------------------------

    @Test
    void teamWithoutOnlineMembersBlocksPass() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        VoteTally.Evaluation eval = evaluate(tally, 1,
                team(0, "红队", player(1)),
                team(1, "蓝队" /* 无在线成员 */));

        assertFalse(eval.passed(), "有队伍没有在线队员 → 永远无法全票通过");
        assertTrue(eval.teams().get(1).offlineBlocked());
        assertEquals(0, eval.teams().get(1).onlineMembers());
        assertEquals(List.of("蓝队"), eval.offlineTeamNames());
        assertTrue(eval.summary().contains("蓝队"));
    }

    @Test
    void emptyTeamListNeverPasses() {
        VoteTally tally = new VoteTally();
        assertFalse(tally.evaluate(List.of(), 1).passed(), "空队伍列表（不在对局中）永不通过");
        assertFalse(tally.evaluate(null, 1).passed(), "null 队伍列表防御性处理为不通过");
    }

    // ------------------------------------------------------------------------------------
    // 3) 重复投票 / 撤回 / 清空时机
    // ------------------------------------------------------------------------------------

    @Test
    void duplicateVoteCountsOnlyOnce() {
        VoteTally tally = new VoteTally();
        assertTrue(tally.cast(player(1), 0));
        assertFalse(tally.cast(player(1), 0), "同一队重复投票不新增");
        assertEquals(1, tally.size());
        assertEquals(1, tally.votesInTeam(0));
        assertEquals(Integer.valueOf(0), tally.teamOf(player(1)));
    }

    @Test
    void cancelRemovesVoteAndBreaksPass() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        VoteTally.TeamInfo[] teams = new VoteTally.TeamInfo[] {
                team(0, "红队", player(1)),
                team(1, "蓝队", player(2))
        };
        assertTrue(tally.evaluate(List.of(teams), 1).passed());

        assertTrue(tally.cancel(player(2)), "撤回成功");
        assertFalse(tally.isVoted(player(2)));
        assertNull(tally.teamOf(player(2)));
        assertFalse(tally.evaluate(List.of(teams), 1).passed(), "撤回后不再全票通过");
        assertFalse(tally.cancel(player(2)), "没投过票时撤回返回 false");
    }

    @Test
    void clearAllVotesActsLikeNewRound() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        VoteTally.TeamInfo[] teams = new VoteTally.TeamInfo[] {
                team(0, "红队", player(1)),
                team(1, "蓝队", player(2))
        };
        assertTrue(tally.evaluate(List.of(teams), 1).passed());

        tally.clear();
        assertEquals(0, tally.size());
        assertFalse(tally.isVoted(player(1)));
        VoteTally.Evaluation afterClear = tally.evaluate(List.of(teams), 1);
        assertFalse(afterClear.passed(), "清空后（新回合/已跳维）需要重新投票");
        assertEquals(0, afterClear.totalVotes());
    }

    // ------------------------------------------------------------------------------------
    // 4) 掉线 / 换队：票以「当前在线队伍成员」为准，失效票可被 prune 掉
    // ------------------------------------------------------------------------------------

    @Test
    void pruneRemovesVotesOfPlayersNoLongerOnline() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        tally.cast(player(2), 1);
        int pruned = tally.prune(List.of(team(0, "红队", player(1))));
        assertEquals(1, pruned, "蓝队玩家已掉线/不在快照里 → 那张票失效并被删除");
        assertTrue(tally.isVoted(player(1)));
        assertFalse(tally.isVoted(player(2)));
        assertEquals(1, tally.size());
    }

    @Test
    void pruneWithEmptySnapshotRemovesAllVotes() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        assertEquals(1, tally.prune(List.of()));
        assertTrue(tally.isEmpty());
    }

    @Test
    void voteIsCountedByCurrentTeamMembershipNotCastTimeTeam() {
        // 玩家 1 投票时在 0 队，但快照里已经换到 1 队：票只算给 1 队，不会给 0 队凑数。
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        VoteTally.Evaluation eval = evaluate(tally, 1,
                team(0, "红队", player(3)),
                team(1, "蓝队", player(1)));

        assertEquals(0, eval.teams().get(0).votes(), "旧队不计数");
        assertEquals(1, eval.teams().get(1).votes(), "当前所在队计数");
        assertFalse(eval.passed(), "红队没人投 → 不通过");
        assertEquals(1, eval.totalVotes());
    }

    @Test
    void votesInTeamCountsCastTimeTeamForDisplayOnly() {
        VoteTally tally = new VoteTally();
        tally.cast(player(1), 0);
        assertEquals(1, tally.votesInTeam(0));
        assertEquals(0, tally.votesInTeam(1));
    }

    // ------------------------------------------------------------------------------------
    // 5) TeamInfo / 查找工具
    // ------------------------------------------------------------------------------------

    @Test
    void teamInfoDeduplicatesMembersAndKeepsOrder() {
        VoteTally.TeamInfo info = new VoteTally.TeamInfo(0, "红队",
                List.of(player(1), player(2), player(1)));
        assertEquals(2, info.onlineCount());
        assertEquals(List.of(player(1), player(2)), info.onlineMembers());
    }

    @Test
    void teamInfoDefensiveForNullNameAndNullMembers() {
        VoteTally.TeamInfo info = new VoteTally.TeamInfo(2, null, null);
        assertEquals("team2", info.teamName());
        assertEquals(0, info.onlineCount());
    }

    @Test
    void findTeamOfReturnsOwningTeamOrNull() {
        List<VoteTally.TeamInfo> teams = List.of(
                team(0, "红队", player(1)),
                team(1, "蓝队", player(2)));
        assertEquals(0, VoteTally.findTeamOf(teams, player(1)).teamIndex());
        assertEquals(1, VoteTally.findTeamOf(teams, player(2)).teamIndex());
        assertNull(VoteTally.findTeamOf(teams, player(9)), "不在任何队伍 → null");
        assertNull(VoteTally.findTeamOf(null, player(1)));
        assertNull(VoteTally.findTeamOf(teams, null));
    }
}
