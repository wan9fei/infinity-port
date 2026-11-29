package net.jhjack.gameplay.relay.vote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link VoteSkipPolicy} 的纯逻辑单测：票数阈值、在线人数封顶、跳维冷却的纯计算。
 *
 * <p>这些函数被 {@code /relay vote} 命令层与 {@link VoteTally} 共用，必须与配置语义一致：
 * 「每队至少 1 票」是硬要求（配置 0/负数不能退化成 0 票通过），冷却按 20 tick/秒换算。
 */
class VoteSkipPolicyTest {

    @Test
    void effectiveVotesPerTeamIsAtLeastOne() {
        assertEquals(1, VoteSkipPolicy.effectiveVotesPerTeam(0), "配置 0 按 1 处理");
        assertEquals(1, VoteSkipPolicy.effectiveVotesPerTeam(-5), "负数按 1 处理");
        assertEquals(1, VoteSkipPolicy.effectiveVotesPerTeam(1));
        assertEquals(3, VoteSkipPolicy.effectiveVotesPerTeam(3));
    }

    @Test
    void requiredVotesIsCappedByOnlineMembers() {
        assertEquals(2, VoteSkipPolicy.requiredVotes(2, 0), "无在线成员时仍返回配置阈值（该队会被判 offlineBlocked）");
        assertEquals(1, VoteSkipPolicy.requiredVotes(2, 1), "配置 2 但只有 1 人在线 → 需要 1 票");
        assertEquals(2, VoteSkipPolicy.requiredVotes(2, 2));
        assertEquals(2, VoteSkipPolicy.requiredVotes(2, 5), "在线人数足够时取配置阈值");
        assertEquals(1, VoteSkipPolicy.requiredVotes(0, 4), "配置 0 → 1 票");
        assertEquals(1, VoteSkipPolicy.requiredVotes(-1, 0), "配置负数 → 1 票");
    }

    @Test
    void cooldownTicksConvertsSecondsAtTwentyTicksPerSecond() {
        assertEquals(0L, VoteSkipPolicy.cooldownTicks(0));
        assertEquals(0L, VoteSkipPolicy.cooldownTicks(-3), "负数按 0");
        assertEquals(200L, VoteSkipPolicy.cooldownTicks(10));
        assertEquals(40L, VoteSkipPolicy.cooldownTicks(2));
    }

    @Test
    void cooldownActiveBoundaries() {
        assertTrue(VoteSkipPolicy.cooldownActive(100, 101), "还没到冷却结束 tick → 生效");
        assertTrue(VoteSkipPolicy.cooldownActive(100, 200));
        assertFalse(VoteSkipPolicy.cooldownActive(100, 100), "到点即结束冷却");
        assertFalse(VoteSkipPolicy.cooldownActive(101, 100), "已过冷却");
    }

    @Test
    void remainingCooldownSecondsRoundsUp() {
        assertEquals(0, VoteSkipPolicy.remainingCooldownSeconds(100, 100), "已结束 → 0");
        assertEquals(0, VoteSkipPolicy.remainingCooldownSeconds(101, 100));
        assertEquals(1, VoteSkipPolicy.remainingCooldownSeconds(100, 101), "剩 1 tick → 1 秒");
        assertEquals(1, VoteSkipPolicy.remainingCooldownSeconds(100, 120), "剩 20 tick = 1 秒");
        assertEquals(2, VoteSkipPolicy.remainingCooldownSeconds(100, 121), "剩 21 tick → 向上取整 2 秒");
        assertEquals(3, VoteSkipPolicy.remainingCooldownSeconds(100, 150), "剩 50 tick → 3 秒");
    }

    @Test
    void tenSecondCooldownMatchesManagerTickMath() {
        long until = 100L + VoteSkipPolicy.cooldownTicks(10);
        assertEquals(300L, until);
        assertTrue(VoteSkipPolicy.cooldownActive(280, until));
        assertFalse(VoteSkipPolicy.cooldownActive(300, until));
        assertEquals(1, VoteSkipPolicy.remainingCooldownSeconds(299, until));
    }
}
