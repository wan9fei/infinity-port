package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * {@link BingoProgressPreserver} 纯逻辑单测：验证 {@code /relay remove} 迁移队伍进度时的键冲突、
 * 时间先后合并以及玩家换队隔离。
 */
class BingoProgressPreserverTest {

    private record FakeCapture(String teamKey, Instant at) {}

    private static FakeCapture earlier(FakeCapture a, FakeCapture b) {
        return a.at().isBefore(b.at()) ? a : b;
    }

    @Test
    void movesRemovedPlayersCaptureToDeterministicTeamSentinel() {
        UUID alice = UUID.randomUUID();
        Map<UUID, FakeCapture> players = new HashMap<>();
        Instant t1 = Instant.parse("2026-01-01T00:01:00Z");
        players.put(alice, new FakeCapture("red", t1));

        boolean moved = BingoProgressPreserver.preserveCapture(
                players, alice, FakeCapture::teamKey, BingoProgressPreserverTest::earlier);

        assertTrue(moved);
        assertFalse(players.containsKey(alice), "原玩家 UUID 必须移出，防止其加入他队时覆盖进度");
        UUID redKeep = BingoProgressPreserver.teamSentinelUuid("red");
        assertNotEquals(alice, redKeep);
        assertEquals(new FakeCapture("red", t1), players.get(redKeep));
    }

    @Test
    void keepsEarliestInstantWhenMultipleRemovedTeammatesCompletedSameObjective() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        Instant early = Instant.parse("2026-01-01T00:01:00Z");
        Instant late = Instant.parse("2026-01-01T00:03:00Z");
        Map<UUID, FakeCapture> players = new HashMap<>();
        players.put(alice, new FakeCapture("blue", late));
        players.put(bob, new FakeCapture("blue", early));

        assertTrue(BingoProgressPreserver.preserveCapture(
                players, alice, FakeCapture::teamKey, BingoProgressPreserverTest::earlier));
        assertTrue(BingoProgressPreserver.preserveCapture(
                players, bob, FakeCapture::teamKey, BingoProgressPreserverTest::earlier));

        UUID blueKeep = BingoProgressPreserver.teamSentinelUuid("blue");
        assertEquals(1, players.size());
        assertEquals(early, players.get(blueKeep).at());
    }

    @Test
    void ignoresMissingPlayerOrBlankTeamKey() {
        UUID stranger = UUID.randomUUID();
        Map<UUID, FakeCapture> players = new HashMap<>();
        assertFalse(BingoProgressPreserver.preserveCapture(
                players, stranger, FakeCapture::teamKey, BingoProgressPreserverTest::earlier));

        players.put(stranger, new FakeCapture(" ", Instant.now()));
        assertFalse(BingoProgressPreserver.preserveCapture(
                players, stranger, FakeCapture::teamKey, BingoProgressPreserverTest::earlier));
        assertFalse(players.containsKey(stranger));
    }
}
