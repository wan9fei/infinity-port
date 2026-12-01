package net.jhjack.gameplay.bingo;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import me.jfenn.bingo.common.card.objective.BingoObjectiveCapture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 在对局中把某位成员移出队列/旁观（{@code /relay remove}）时，保留该成员已为原队伍拿下的 Bingo 进度。
 *
 * <p>YA Bingo 在收到 {@code TeamChangedEvent} 时会对每张卡调用 {@code BingoCard#removePlayer(UUID)}，
 * 删除每个目标的 {@code players} 与 {@code playersHolding} 中以该玩家 UUID 为键的记录。
 * 只要把该玩家留下的捕获条目（{@link BingoObjectiveCapture}）迁移到一个按原队伍 {@code teamKey}
 * 派生的合成占位 UUID 下：
 * <ul>
 *   <li>原队伍仍保有已达成格与 {@code some_of}/{@code all_of} 子目标的捕获记录；</li>
 *   <li>玩家原 UUID 被清空，若之后加入其他队伍不会串占进度。</li>
 * </ul>
 */
public final class BingoProgressPreserver {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static final java.lang.reflect.Method GET_TEAM_METHOD = resolveGetTeamMethod();

    private BingoProgressPreserver() {}

    private static java.lang.reflect.Method resolveGetTeamMethod() {
        try {
            return BingoObjectiveCapture.class.getMethod("getTeam-zo6Dpdc");
        } catch (Throwable t) {
            LOG.warn("[gameplay] 无法解析 BingoObjectiveCapture#getTeam-zo6Dpdc(): {}", t.toString());
            return null;
        }
    }

    /** 由队伍键派生的确定性占位 UUID，用于在队员离开后继续锚定该队的达成记录。 */
    public static UUID teamSentinelUuid(String teamKey) {
        String normalized = teamKey == null ? "" : teamKey;
        return UUID.nameUUIDFromBytes(("infinity_gameplay:team_keep:" + normalized)
                .getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 把 {@code card} 中属于 {@code playerId} 的已完成/持有记录迁移到各自原队伍的占位 UUID 下。
     *
     * @return 成功保留（迁移）的条目数量
     */
    public static int preserveTeamProgress(BingoCard card, UUID playerId) {
        if (card == null || playerId == null) {
            return 0;
        }
        int preserved = 0;
        for (BingoObjective objective : card.getObjectives().values()) {
            if (objective == null) {
                continue;
            }
            preserved += migrateObjectiveMap(
                    objective.getPlayers(),
                    objective::setPlayers,
                    playerId);
            preserved += migrateObjectiveMap(
                    objective.getPlayersHolding(),
                    objective::setPlayersHolding,
                    playerId);
        }
        if (preserved > 0) {
            LOG.info("[gameplay] 成员 {} 离队/旁观：已为原 Bingo 队伍保留 {} 条目标进度记录",
                    playerId, preserved);
        }
        return preserved;
    }

    private static int migrateObjectiveMap(
            Map<UUID, BingoObjectiveCapture> map,
            java.util.function.Consumer<Map<UUID, BingoObjectiveCapture>> setter,
            UUID playerId) {
        if (map == null || !map.containsKey(playerId)) {
            return 0;
        }
        try {
            return preserveCapture(map, playerId, BingoProgressPreserver::teamKeyOf,
                    BingoProgressPreserver::earlierCapture) ? 1 : 0;
        } catch (UnsupportedOperationException immutable) {
            Map<UUID, BingoObjectiveCapture> copy = new HashMap<>(map);
            boolean moved = preserveCapture(copy, playerId, BingoProgressPreserver::teamKeyOf,
                    BingoProgressPreserver::earlierCapture);
            if (moved) {
                setter.accept(copy);
                return 1;
            }
            return 0;
        }
    }

    private static String teamKeyOf(BingoObjectiveCapture capture) {
        if (capture == null || GET_TEAM_METHOD == null) {
            return null;
        }
        try {
            Object result = GET_TEAM_METHOD.invoke(capture);
            return result == null ? null : result.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static BingoObjectiveCapture earlierCapture(BingoObjectiveCapture existing, BingoObjectiveCapture incoming) {
        if (existing == null || existing.getInstant() == null) {
            return incoming;
        }
        if (incoming == null || incoming.getInstant() == null) {
            return existing;
        }
        return incoming.getInstant().isBefore(existing.getInstant()) ? incoming : existing;
    }

    /**
     * 纯逻辑版本（便于无 MC/Bingo 运行时的单测）：从 {@code captures} 摘出 {@code playerId} 的条目，
     * 按 {@code teamKeyExtractor} 生成 {@link #teamSentinelUuid(String)} 并合入同 map。
     */
    static <V> boolean preserveCapture(
            Map<UUID, V> captures,
            UUID playerId,
            Function<V, String> teamKeyExtractor,
            BinaryOperator<V> conflictResolver) {
        if (captures == null || playerId == null) {
            return false;
        }
        V removed = captures.remove(playerId);
        if (removed == null) {
            return false;
        }
        String teamKey = teamKeyExtractor.apply(removed);
        if (teamKey == null || teamKey.isBlank()) {
            return false;
        }
        UUID keepId = teamSentinelUuid(teamKey);
        captures.merge(keepId, removed, conflictResolver);
        return true;
    }
}
