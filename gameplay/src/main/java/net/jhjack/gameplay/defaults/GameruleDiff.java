package net.jhjack.gameplay.defaults;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 纯逻辑的 gamerule 差异计算：预设（远程基线 + 覆盖）vs 某个 level 的当前值。
 *
 * <p>当前值由命令层从 {@code GameRules#getAsString(GameRule)} 读出（规范字符串），
 * 本类只做字符串/类型规范化与比较，不依赖 Minecraft。
 */
public final class GameruleDiff {

    /** 一条需要改动的规则。 */
    public record Change(String id, String current, String desired, GamerulePreset.Kind kind) {}

    private final List<Change> changes;
    private final int unchanged;
    private final List<String> missingInLevel;
    private final List<String> currentOnly;

    private GameruleDiff(List<Change> changes, int unchanged, List<String> missingInLevel,
            List<String> currentOnly) {
        this.changes = changes;
        this.unchanged = unchanged;
        this.missingInLevel = missingInLevel;
        this.currentOnly = currentOnly;
    }

    /**
     * @param preset        预设规则
     * @param currentValues level 的当前值（id -> {@code GameRules#getAsString}）；可为空 map
     */
    public static GameruleDiff diff(GamerulePreset preset, Map<String, String> currentValues) {
        Map<String, String> current = currentValues == null ? Map.of() : currentValues;
        List<Change> changes = new ArrayList<>();
        int unchanged = 0;
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, GamerulePreset.Value> entry : preset.rules().entrySet()) {
            String id = entry.getKey();
            GamerulePreset.Value want = entry.getValue();
            String actualRaw = current.get(id);
            if (actualRaw == null) {
                missing.add(id);
                continue;
            }
            String actual = normalize(actualRaw, want.kind());
            if (actual.equals(want.serialized())) {
                unchanged++;
            } else {
                changes.add(new Change(id, actual, want.serialized(), want.kind()));
            }
        }
        Map<String, String> rest = new LinkedHashMap<>(current);
        for (String id : preset.rules().keySet()) {
            rest.remove(id);
        }
        List<String> currentOnly = new ArrayList<>(new LinkedHashSet<>(rest.keySet()));
        return new GameruleDiff(changes, unchanged, missing, currentOnly);
    }

    /** 规范化当前值：布尔按大小写不敏感、整数去前导零；非法值原样返回（会被当成 changed）。 */
    static String normalize(String raw, GamerulePreset.Kind kind) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (kind == GamerulePreset.Kind.BOOLEAN) {
            if ("true".equalsIgnoreCase(text)) {
                return "true";
            }
            if ("false".equalsIgnoreCase(text)) {
                return "false";
            }
            return text;
        }
        try {
            return Long.toString(Long.parseLong(text));
        } catch (NumberFormatException e) {
            return text;
        }
    }

    public List<Change> changes() {
        return changes;
    }

    public int changed() {
        return changes.size();
    }

    public int unchanged() {
        return unchanged;
    }

    /** 预设里有、但当前 level 不提供（feature flag / 版本差异）的规则 id。 */
    public List<String> missingInLevel() {
        return missingInLevel;
    }

    /** 当前 level 有、但预设未覆盖的规则 id（26.3 比远程快照多 3 条时会出现）。 */
    public List<String> currentOnly() {
        return currentOnly;
    }
}
