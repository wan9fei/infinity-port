package net.jhjack.gameplay.bingo;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.minecraft.server.MinecraftServer;
import org.slf4j.LoggerFactory;

/** Server thread only. The networking layer checks operator permission on every write. */
public final class BingoSettingsService {
    private static final Gson JSON = new Gson();
    private BingoSettingsService() {}

    private record Settings(boolean probabilityMode, int[] itemDistribution, int[] slotWeights,
                            int allOfMinKinds, int allOfMaxKinds, int revision, int advancementLimit) {}

    private static int revision(GameplayConfig.Bingo config) {
        return JSON.toJson(config).hashCode();
    }

    public static String snapshot() {
        GameplayConfig.Bingo c = GameplayManager.get().config().bingo;
        return JSON.toJson(new Settings(c.probabilityMode, c.itemDistribution, c.slotWeights,
                c.allOfMinKinds, c.allOfMaxKinds, revision(c),
                BingoDistribution.capacity(BingoDistribution.hasPack(GameplayManager.get().server()))));
    }

    public static String save(MinecraftServer server, String json) {
        if (!server.isSameThread()) return "请在服务器主线程保存。";
        String state = BingoStateProbe.state();
        if (!"pregame".equals(state) && !"postgame".equals(state)) {
            return "仅可在 Bingo 准备阶段或结算后修改任务。";
        }
        GameplayManager manager = GameplayManager.get();
        GameplayConfig.Bingo next;
        try {
            next = parse(json, manager.config().bingo);
        } catch (IllegalStateException ex) {
            return "设置已变化，请重新打开任务设置。";
        } catch (RuntimeException ex) {
            return "格数须合计 25，概率须合计 100%，全部集齐范围须在 1–16 种之间。";
        }
        if (!manager.saveBingo(next)) return "配置文件写入失败，未更改设置。";
        if ("pregame".equals(state)) {
            String status = BingoPoolGuard.applyNow(server, manager.config());
            LoggerFactory.getLogger("gameplay").info("[gameplay] Bingo settings applied: {}", status);
        }
        return null;
    }

    static GameplayConfig.Bingo parse(String json, GameplayConfig.Bingo current) {
        if (json == null || json.length() > 2048) throw new IllegalArgumentException();
        JsonObject data = JsonParser.parseString(json).getAsJsonObject();
        if (!data.getAsJsonPrimitive("probabilityMode").isBoolean()) throw new IllegalArgumentException();
        if (integer(data.get("revision")) != revision(current)) throw new IllegalStateException();
        int[] fixed = array(data, "itemDistribution", 25);
        int[] weights = array(data, "slotWeights", 100);
        int min = integer(data.get("allOfMinKinds")), max = integer(data.get("allOfMaxKinds"));
        if (min < 1 || max < min || max > 16) throw new IllegalArgumentException();
        GameplayConfig.Bingo next = JSON.fromJson(JSON.toJson(current), GameplayConfig.Bingo.class);
        next.itemDistribution = fixed;
        next.slotWeights = weights;
        next.probabilityMode = data.get("probabilityMode").getAsBoolean();
        next.allOfMinKinds = min;
        next.allOfMaxKinds = max;
        next.applyCardDifficulty = true;
        next.applyFilter = true;
        next.filter = GameplayConfig.DEFAULT_BINGO_FILTER;
        next.randomizeCompositeGoals = true;
        return next;
    }

    private static int integer(com.google.gson.JsonElement e) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException();
        return Integer.parseInt(e.getAsString());
    }

    private static int[] array(JsonObject data, String key, int total) {
        var input = data.getAsJsonArray(key);
        if (input.size() != GameplayConfig.TIER_COUNT) throw new IllegalArgumentException();
        int[] values = new int[GameplayConfig.TIER_COUNT];
        for (int i = 0; i < values.length; i++) values[i] = integer(input.get(i));
        if (!BingoDistribution.valid(values, total)) throw new IllegalArgumentException();
        return values;
    }
}
