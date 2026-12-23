package net.jhjack.gameplay.bingo;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import me.jfenn.bingo.platform.player.PlayerProfile;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import org.slf4j.LoggerFactory;

/** Server thread only. An increment belongs to the runner's team at the instant of the kill. */
public final class TeamKillProgress {
    private static final String TABLE =
            "/data/infinity_bingo/yet-another-minecraft-bingo/tierlists/infinity_extra_goals.tierlist.json";
    private static final String PREFIX = "infinity_bingo:kill_";
    private static final Map<String, String> OBJECTIVES = readObjectives();
    private static final Set<String> ENTITIES = Set.copyOf(OBJECTIVES.values());
    private static final TeamKillLedger LEDGER = new TeamKillLedger();

    private TeamKillProgress() {}

    private static Map<String, String> readObjectives() {
        try (var in = TeamKillProgress.class.getResourceAsStream(TABLE)) {
            if (in == null) throw new IOException("Missing " + TABLE);
            var table = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            var entries = new HashMap<String, String>();
            for (var element : table.getAsJsonArray("C")) {
                String id = element.getAsString();
                if (id.startsWith(PREFIX)) entries.put(id, "minecraft:" + id.substring(PREFIX.length()));
            }
            return Map.copyOf(entries);
        } catch (IOException | RuntimeException e) {
            LoggerFactory.getLogger("gameplay").error("Cannot read legacy Bingo kill objectives", e);
            return Map.of();
        }
    }

    public static void reset() {
        LEDGER.clear();
    }

    public static void killed(ServerPlayer player, EntityType<?> type, int amount) {
        if (amount <= 0 || !TeamAdvancementSync.canEarnTask(player)) return;
        var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if (key == null) return;
        String entity = key.toString();
        if (!ENTITIES.contains(entity)) return;
        var api = BingoApi.getINSTANCE();
        if (api == null) return;
        var team = TeamAdvancementSync.teamOf(api, player.getUUID());
        if (team != null) {
            LEDGER.record(team.getId(), entity, amount, player.getUUID(), player.getGameProfile().name());
        }
    }

    static boolean matches(String id, String stat, String entity, boolean relative, int required) {
        return relative && required > 0 && required <= TeamKillLedger.MAX_REQUIRED
                && "minecraft:killed".equals(stat) && entity != null && entity.equals(OBJECTIVES.get(id));
    }

    private static boolean managed(BingoObjective.StatsEntry entry) {
        var data = entry.getData();
        return matches(entry.getId(), data.getStatType(), data.getStatName(), data.getRelative(), entry.getValueMin());
    }

    /** -1 leaves other stats, custom counters and the example kill_any_10 to YAMB. */
    public static int value(BingoObjective.StatsEntry entry, UUID member) {
        if (!managed(entry)) return -1;
        var api = BingoApi.getINSTANCE();
        if (api == null) return 0;
        var team = TeamAdvancementSync.teamOf(api, member);
        return team == null ? 0 : LEDGER.count(team.getId(), entry.getData().getStatName());
    }

    public static PlayerProfile scoringPlayer(String team, BingoObjective.StatsEntry entry, PlayerProfile fallback) {
        if (!managed(entry)) return fallback;
        var earner = LEDGER.earner(team, entry.getData().getStatName(), entry.getValueMin());
        return earner == null ? null : new PlayerProfile(earner.player(), earner.name());
    }
}
