package net.jhjack.gameplay.bingo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Filters players on the relay spectator scoreboard team ({@code relay_gray}) out of
 * {@code /bingo shuffleteams} so non-participating spectators are never drafted into Bingo teams
 * (#3).
 */
public final class BingoTeamShuffleFilter {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** Vanilla scoreboard team name used by {@code relay-survival} for non-participating spectators. */
    public static final String RELAY_GRAY_TEAM = "relay_gray";

    private BingoTeamShuffleFilter() {}

    public static boolean isExcludedTeamName(String teamName) {
        return RELAY_GRAY_TEAM.equals(teamName);
    }

    public static boolean isExcludedPlayer(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        PlayerTeam team = player.getTeam();
        return team != null && isExcludedTeamName(team.getName());
    }

    /**
     * Returns a copy of {@code handles} omitting any element whose resolved team name or
     * {@link ServerPlayer} is in {@value #RELAY_GRAY_TEAM}.
     */
    public static <T> List<T> filterEligibleByTeamName(List<T> handles,
            Function<T, String> teamNameExtractor) {
        if (handles == null || handles.isEmpty()) {
            return handles;
        }
        List<T> filtered = new ArrayList<>(handles.size());
        int excluded = 0;
        for (T handle : handles) {
            String teamName = handle == null ? null : teamNameExtractor.apply(handle);
            if (isExcludedTeamName(teamName)) {
                excluded++;
                continue;
            }
            filtered.add(handle);
        }
        if (excluded > 0) {
            LOG.info("[gameplay] /bingo shuffleteams 已自动排除 {} 名 {} 旁观玩家",
                    excluded, RELAY_GRAY_TEAM);
        }
        return filtered;
    }

    public static <T> List<T> filterEligible(List<T> handles,
            Function<T, ServerPlayer> playerExtractor) {
        return filterEligibleByTeamName(handles, handle -> {
            ServerPlayer player = playerExtractor.apply(handle);
            if (player == null) {
                return null;
            }
            PlayerTeam team = player.getTeam();
            return team == null ? null : team.getName();
        });
    }
}
