package net.jhjack.gameplay.defaults;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code gamerules.json} 预设：远程 26.3 gamerule 基线 + 本预设的显式覆盖。
 *
 * <p>文件格式（0.9.34）：
 *
 * <pre>{@code
 * {
 *   "baseline":  { "keep_inventory": true, "fire_spread_radius_around_player": 128, ... },
 *   "overrides": { "fire_spread_radius_around_player": -1 }
 * }
 * }</pre>
 *
 * <p>也兼容「扁平对象」（没有任何 {@code baseline/overrides} 键时，整个对象就是基线，没有覆盖）。
 * 兼容性只为了手改/测试方便；仓库里的资源文件始终是结构化格式。
 *
 * <p>值只支持布尔与整数（26.3 GameRule 只有 BOOL / INT 两种类型）；其余类型视为非法预设。
 * 本类不依赖 Minecraft，因此可在纯逻辑单测里直接跑。
 */
public final class GamerulePreset {

    /** gamerule 值类型（26.3 {@code GameRuleType} 只有 BOOL / INT）。 */
    public enum Kind {
        BOOLEAN,
        INTEGER
    }

    /**
     * 一条预设规则。
     *
     * @param id        26.3 snake_case 规则 id（{@code GameRule#id()}）
     * @param kind      值类型
     * @param serialized 规范序列化值：布尔为 {@code "true"}/{@code "false"}，整数为十进制字符串
     */
    public record Value(String id, Kind kind, String serialized) {
        public boolean asBoolean() {
            return Boolean.parseBoolean(serialized);
        }

        public int asInt() {
            return Integer.parseInt(serialized);
        }
    }

    private final Map<String, Value> rules;
    private final int baselineCount;
    private final int overrideCount;
    private final int overridesThatActuallyChanged;

    private GamerulePreset(Map<String, Value> rules, int baselineCount, int overrideCount,
            int overridesThatActuallyChanged) {
        this.rules = rules;
        this.baselineCount = baselineCount;
        this.overrideCount = overrideCount;
        this.overridesThatActuallyChanged = overridesThatActuallyChanged;
    }

    /** 解析预设 JSON；格式非法抛 {@link IllegalArgumentException}（命令层会捕获并报告 skipped）。 */
    public static GamerulePreset parse(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            throw new IllegalArgumentException("gamerules.json 为空");
        }
        JsonObject root;
        try {
            JsonElement element = JsonParser.parseString(jsonText);
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("gamerules.json 顶层必须是 JSON 对象");
            }
            root = element.getAsJsonObject();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("gamerules.json 不是合法 JSON: " + e.getMessage(), e);
        }

        JsonObject baseline;
        JsonObject overrides;
        if (root.has("baseline") || root.has("overrides")) {
            baseline = childObject(root, "baseline");
            overrides = childObject(root, "overrides");
        } else {
            baseline = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                if (!entry.getKey().startsWith("$")) {
                    baseline.add(entry.getKey(), entry.getValue());
                }
            }
            overrides = new JsonObject();
        }

        Map<String, Value> rules = new LinkedHashMap<>();
        int base = collect(baseline, rules, "baseline");
        int over = 0;
        int overChanged = 0;
        for (Map.Entry<String, JsonElement> entry : overrides.entrySet()) {
            Value value = toValue(entry.getKey(), entry.getValue(), "overrides");
            Value previous = rules.get(entry.getKey());
            rules.put(entry.getKey(), value);
            over++;
            if (previous != null && !previous.serialized().equals(value.serialized())) {
                overChanged++;
            }
        }
        if (base == 0 && over == 0) {
            throw new IllegalArgumentException("gamerules.json 没有任何规则");
        }
        return new GamerulePreset(rules, base, over, overChanged);
    }

    private static JsonObject childObject(JsonObject root, String name) {
        JsonElement element = root.get(name);
        if (element == null || element.isJsonNull()) {
            return new JsonObject();
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("gamerules.json 的 " + name + " 必须是对象");
        }
        return element.getAsJsonObject();
    }

    private static int collect(JsonObject object, Map<String, Value> rules, String where) {
        int count = 0;
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            if (entry.getKey().startsWith("$")) {
                continue;
            }
            rules.put(entry.getKey(), toValue(entry.getKey(), entry.getValue(), where));
            count++;
        }
        return count;
    }

    private static Value toValue(String id, JsonElement element, String where) {
        if (id == null || !id.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException(where + " 里的规则 id 非法: " + id);
        }
        if (element == null || !element.isJsonPrimitive()) {
            throw new IllegalArgumentException(where + "." + id + " 的值必须是布尔或整数");
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return new Value(id, Kind.BOOLEAN, primitive.getAsBoolean() ? "true" : "false");
        }
        if (primitive.isNumber()) {
            String text = primitive.getAsString();
            long parsed;
            try {
                parsed = Long.parseLong(text);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(where + "." + id + " 必须是整数: " + text, e);
            }
            if (parsed > Integer.MAX_VALUE || parsed < Integer.MIN_VALUE) {
                throw new IllegalArgumentException(where + "." + id + " 整数越界: " + text);
            }
            return new Value(id, Kind.INTEGER, Long.toString(parsed));
        }
        throw new IllegalArgumentException(where + "." + id + " 的值类型不支持（只支持布尔/整数）: " + primitive);
    }

    /** 生效规则（基线 + 覆盖，按插入顺序；覆盖不会改变 id 的既有顺序）。 */
    public Map<String, Value> rules() {
        return java.util.Collections.unmodifiableMap(rules);
    }

    public Value get(String id) {
        return rules.get(id);
    }

    public int size() {
        return rules.size();
    }

    public int baselineCount() {
        return baselineCount;
    }

    public int overrideCount() {
        return overrideCount;
    }

    /** 覆盖里「真的改变了基线值」的条数（e.g. fire_spread 128 -> -1 记为 1）。 */
    public int overridesThatActuallyChanged() {
        return overridesThatActuallyChanged;
    }

    public String describe() {
        return baselineCount + " 条基线 + " + overrideCount + " 条覆盖（其中实际改动 "
                + overridesThatActuallyChanged + " 条）";
    }
}
