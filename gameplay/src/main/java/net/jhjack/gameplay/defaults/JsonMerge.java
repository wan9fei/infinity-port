package net.jhjack.gameplay.defaults;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 纯逻辑的 JSON 深度合并：把预设值写进用户现有配置文件，同时保留现有文件里预设没有的键。
 *
 * <p>规则：对象递归合并；数组/标量整体比较，不同则替换。用于
 * {@code infinity-gameplay.json}、{@code relay-survival.json}、Bingo 的
 * {@code game-options.json} 三份 JSON 配置。
 *
 * <p>合并结果完全由输入决定：同一份 existing + preset 多次合并，changed 恒为 0，
 * 这是 {@code /gameplay defaults} 幂等的核心。
 */
public final class JsonMerge {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 合并差异。 */
    public record Result(JsonObject merged, int changed, int added, int unchanged,
            List<String> changedPaths, List<String> addedPaths) {
        public boolean hasChanges() {
            return changed > 0 || added > 0;
        }
    }

    private JsonMerge() {}

    /** 解析 JSON 文本，非法抛 {@link IllegalArgumentException}。 */
    public static JsonObject parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("JSON 为空");
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("顶层必须是 JSON 对象");
            }
            return element.getAsJsonObject();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("不是合法 JSON: " + e.getMessage(), e);
        }
    }

    /**
     * 合并预设到现有配置。
     *
     * @param existing 现有 JSON（可为 {@code null}，视为空对象）
     * @param preset   预设 JSON
     */
    public static Result merge(JsonObject existing, JsonObject preset) {
        JsonObject working = existing == null
                ? new JsonObject()
                : JsonParser.parseString(GSON.toJson(existing)).getAsJsonObject();
        Stats stats = new Stats();
        mergeObject(working, preset, "", stats);
        return new Result(working, stats.changed, stats.added, stats.unchanged,
                List.copyOf(stats.changedPaths), List.copyOf(stats.addedPaths));
    }

    private static void mergeObject(JsonObject target, JsonObject preset, String prefix, Stats stats) {
        for (Map.Entry<String, JsonElement> entry : preset.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith("$")) {
                // 文档/注释字段（e.g. gamerules.json 的 $comment）不进入配置文件的合并。
                continue;
            }
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            JsonElement want = entry.getValue();
            JsonElement current = target.get(key);
            if (current == null) {
                if (want.isJsonNull()) {
                    // null 预设值 == 「用默认值」：Bingo 等 mod 的 canonical 写盘会省略 null 默认键，
                    // 若这里算 added，命令会每次把 timeLimit:null 写回去、下一次又缺失，破坏幂等。
                    // 语义上缺键与 null 等价，因此计为 unchanged 且不写回。
                    stats.unchanged++;
                    continue;
                }
                target.add(key, deepCopy(want));
                stats.added++;
                stats.addedPaths.add(path);
                continue;
            }
            if (current.isJsonObject() && want.isJsonObject()) {
                mergeObject(current.getAsJsonObject(), want.getAsJsonObject(), path, stats);
                continue;
            }
            if (current.equals(want)) {
                stats.unchanged++;
            } else {
                target.add(key, deepCopy(want));
                stats.changed++;
                stats.changedPaths.add(path);
            }
        }
    }

    private static JsonElement deepCopy(JsonElement element) {
        return JsonParser.parseString(GSON.toJson(element));
    }

    /** 规范序列化（Gson pretty + 尾部换行），与 GameplayConfig.save 的格式一致。 */
    public static String render(JsonObject object) {
        return GSON.toJson(object) + System.lineSeparator();
    }

    /** 用于「读文件再合并」场景：解析失败返回 null（命令层跳过并报告）。 */
    public static JsonObject tryParse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final class Stats {
        int changed;
        int added;
        int unchanged;
        final List<String> changedPaths = new ArrayList<>();
        final List<String> addedPaths = new ArrayList<>();
    }
}
