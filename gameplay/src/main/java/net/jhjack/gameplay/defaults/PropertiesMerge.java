package net.jhjack.gameplay.defaults;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 纯逻辑的 {@code server.properties} 合并：只写预设里的公开 gameplay 键，
 * 保留现有文件（含未知键、注释、顺序、换行风格），并防御性剔除 host/secret 键。
 *
 * <p>符合任务要求：
 *
 * <ul>
 *   <li>只合并目标键，从不删除未知键；</li>
 *   <li>host-specific / secret 键即使出现在预设里也会被剔除并报告（测试覆盖）；</li>
 *   <li>已存在且值相同 → unchanged；不存在 → 追加到文件末尾（added）；</li>
 *   <li>没有任何变化时返回与输入完全相同的文本，便于命令层「不写文件、changed=0」。</li>
 * </ul>
 */
public final class PropertiesMerge {

    /** 绝对禁止从预设写入的 host-specific / secret 键（精确匹配）。 */
    private static final Set<String> HOST_SPECIFIC_KEYS = new LinkedHashSet<>(List.of(
            "server-port", "server-ip", "query.port", "rcon.port", "rcon.password",
            "motd", "level-seed", "white-list", "enforce-whitelist",
            "bug-report-link", "enable-jmx-monitoring", "enable-query", "accepts-transfers",
            "snooper-enabled", "initial-enabled-packs", "initial-disabled-packs",
            "generator-settings", "require-resource-pack"));

    /** 前缀禁止（resource-pack* / management-server* / text-filtering*）。 */
    private static final List<String> HOST_SPECIFIC_PREFIXES = List.of(
            "resource-pack", "management-server", "text-filtering");

    /** 清洗后的预设。 */
    public record Sanitized(Map<String, String> keys, List<String> skippedHostKeys) {}

    /** 合并差异。 */
    public record Result(String text, int changed, int unchanged, int added,
            List<String> changedKeys, List<String> addedKeys, List<String> removedDuplicates) {
        public boolean hasChanges() {
            return changed > 0 || added > 0 || !removedDuplicates.isEmpty();
        }
    }

    private PropertiesMerge() {}

    /** 读取预设文本（{@code key=value} 行；{@code #}/{@code !} 开头为注释）。 */
    public static Map<String, String> parsePreset(String text) {
        Map<String, String> keys = new LinkedHashMap<>();
        if (text == null) {
            return keys;
        }
        for (String rawLine : text.split("\n", -1)) {
            String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                continue;
            }
            KeyValue kv = split(trimmed);
            if (kv == null || kv.key().isEmpty()) {
                continue;
            }
            keys.put(kv.key(), kv.value());
        }
        return keys;
    }

    /** 过滤 host/secret 键（任务要求：不允许把远程端口/密码/主机名写进预设/资源）。 */
    public static Sanitized sanitizePreset(Map<String, String> desired) {
        Map<String, String> kept = new LinkedHashMap<>();
        List<String> skipped = new ArrayList<>();
        for (Map.Entry<String, String> entry : desired.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().strip();
            if (key.isEmpty()) {
                continue;
            }
            if (isHostSpecific(key)) {
                skipped.add(key);
            } else {
                kept.put(key, entry.getValue());
            }
        }
        return new Sanitized(kept, skipped);
    }

    /**
     * 是否是禁止写入的 host/secret 键。
     *
     * <p>包可见（package-private）便于单测直接断言，不对外暴露修改入口。
     */
    static boolean isHostSpecific(String key) {
        if (key == null) {
            return true;
        }
        String normalized = key.strip().toLowerCase(java.util.Locale.ROOT);
        if (HOST_SPECIFIC_KEYS.contains(normalized)) {
            return true;
        }
        for (String prefix : HOST_SPECIFIC_PREFIXES) {
            if (normalized.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把目标键合并进现有 server.properties 文本。
     *
     * <p>更新「最后一次出现」的键（Java {@link java.util.Properties} 语义是后者覆盖前者），
     * 若同一键出现多次则把更早的重复行删掉（避免旧值残留歧义）。文件末尾是否保留换行
     * 沿用输入文件。
     */
    public static Result merge(String existingText, Map<String, String> desired) {
        Map<String, String> safeDesired = desired == null ? Map.of() : desired;
        if (existingText == null || existingText.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            List<String> addedKeys = new ArrayList<>();
            for (Map.Entry<String, String> entry : safeDesired.entrySet()) {
                sb.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
                addedKeys.add(entry.getKey());
            }
            return new Result(sb.toString(), 0, 0, addedKeys.size(), List.of(), addedKeys, List.of());
        }

        String newline = existingText.contains("\r\n") ? "\r\n" : "\n";
        boolean trailingNewline = existingText.endsWith("\n") || existingText.endsWith("\r");
        List<String> lines = new ArrayList<>();
        for (String raw : existingText.split("\n", -1)) {
            lines.add(raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw);
        }
        if (trailingNewline && !lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }

        // 每个目标键出现的所有行下标（按行号升序）。
        Map<String, List<Integer>> occurrences = new LinkedHashMap<>();
        Map<Integer, KeyValue> parsed = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String trimmed = lines.get(i).strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                continue;
            }
            KeyValue kv = split(trimmed);
            if (kv == null) {
                continue;
            }
            parsed.put(i, kv);
            occurrences.computeIfAbsent(kv.key(), k -> new ArrayList<>()).add(i);
        }

        List<String> changedKeys = new ArrayList<>();
        List<String> addedKeys = new ArrayList<>();
        List<String> removedDuplicates = new ArrayList<>();
        Set<Integer> drop = new LinkedHashSet<>();
        Set<Integer> replace = new LinkedHashSet<>();

        for (Map.Entry<String, String> entry : safeDesired.entrySet()) {
            String key = entry.getKey();
            String want = entry.getValue() == null ? "" : entry.getValue();
            List<Integer> hits = occurrences.get(key);
            if (hits == null || hits.isEmpty()) {
                addedKeys.add(key);
                lines.add(key + "=" + want);
                continue;
            }
            for (int idx = 0; idx < hits.size(); idx++) {
                int lineIndex = hits.get(idx);
                KeyValue kv = parsed.get(lineIndex);
                if (idx < hits.size() - 1) {
                    // 重复键：保留最后一条，前面的删掉（值以最后一条为准）。
                    drop.add(lineIndex);
                    removedDuplicates.add(key);
                    continue;
                }
                if (kv.value().equals(want)) {
                    continue; // unchanged
                }
                // 保留键名前缀（可能含有行首空白/注释？这里只处理纯 key=value 行）。
                lines.set(lineIndex, key + "=" + want);
                replace.add(lineIndex);
                changedKeys.add(key);
            }
        }

        List<String> output = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (!drop.contains(i)) {
                output.add(lines.get(i));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < output.size(); i++) {
            sb.append(output.get(i));
            if (i < output.size() - 1 || trailingNewline) {
                sb.append(newline);
            }
        }
        int unchanged = safeDesired.size() - changedKeys.size() - addedKeys.size();
        return new Result(sb.toString(), changedKeys.size(), Math.max(0, unchanged),
                addedKeys.size(), changedKeys, addedKeys, removedDuplicates);
    }

    private record KeyValue(String key, String value) {}

    private static KeyValue split(String line) {
        int eq = line.indexOf('=');
        int colon = line.indexOf(':');
        int sep;
        if (eq < 0) {
            sep = colon;
        } else if (colon < 0) {
            sep = eq;
        } else {
            sep = Math.min(eq, colon);
        }
        if (sep <= 0) {
            return null;
        }
        String key = unescape(line.substring(0, sep).strip());
        String value = unescape(line.substring(sep + 1).strip());
        return new KeyValue(key, value);
    }

    /**
     * 最小 properties 反转义：只处理 {@code \\}、{@code \:}、{@code \=}、{@code \ }。
     * 远程快照里只有 {@code level-type=minecraft\:normal} 需要反转义；其余值都是纯 ASCII。
     */
    static String unescape(String text) {
        if (text.indexOf('\\') < 0) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                if (next == '\\' || next == ':' || next == '=' || next == ' ') {
                    sb.append(next);
                    i++;
                    continue;
                }
                // 未知转义（如 \t/\n）保持原样，交给上层；预设里不会出现。
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
