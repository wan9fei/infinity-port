package net.jhjack.gameplay.defaults;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.9.34 {@code /gameplay defaults} 的静态预设：五项资源（{@code src/main/resources/infinity/gameplay_defaults/}）。
 *
 * <ul>
 *   <li>{@code gamerules.json} —— 远程 26.3 gamerule 基线 + 本预设覆盖（见 {@link GamerulePreset}）；</li>
 *   <li>{@code relay-survival.json} —— relay-survival 配置全文（远程值）；</li>
 *   <li>{@code infinity-gameplay.json} —— 本模组配置全文（远程值，但 relay.soloTurnSeconds=300）；</li>
 *   <li>{@code game-options.json} —— Yet Another Bingo 的 game-options 全文（远程值）；</li>
 *   <li>{@code server.properties} —— 只含公开 gameplay 键的 server.properties 子集（不含 host/secret）。</li>
 * </ul>
 *
 * <p>本类只做「读文本 → 校验 → 解析」，不写文件、不碰 Minecraft，可纯逻辑单测。
 * 缺文件 / 空文件 / 非法 JSON 都是「该类别 skipped」而不是异常：命令会把每类的
 * state + message 打进中文汇总里。
 */
public final class GameplayDefaultsPreset {

    /** 资源目录（jar 内路径前缀）。 */
    public static final String RESOURCE_DIR = "infinity/gameplay_defaults/";

    public static final String GAMERULES = "gamerules.json";
    public static final String RELAY = "relay-survival.json";
    public static final String GAMEPLAY = "infinity-gameplay.json";
    public static final String GAME_OPTIONS = "game-options.json";
    public static final String SERVER_PROPERTIES = "server.properties";

    /** 资源读取器：命令层用 ClassLoader，单测用内存 map。 */
    @FunctionalInterface
    public interface ResourceReader {
        /** @return 资源文本；不存在返回 {@code null} */
        String read(String name) throws IOException;
    }

    /** 某一类预设的加载状态。 */
    public enum State {
        OK,
        MISSING,
        EMPTY,
        INVALID
    }

    /** 某一类预设的加载结果。 */
    public record Section(String name, State state, String text, String message, int keyCount) {
        public boolean usable() {
            return state == State.OK;
        }
    }

    private final Section gamerulesSection;
    private final Section relaySection;
    private final Section gameplaySection;
    private final Section gameOptionsSection;
    private final Section serverPropertiesSection;
    private final GamerulePreset gamerules;
    private final Map<String, String> serverPropertyKeys;
    private final List<String> warnings;

    private GameplayDefaultsPreset(Section gamerulesSection, Section relaySection,
            Section gameplaySection, Section gameOptionsSection, Section serverPropertiesSection,
            GamerulePreset gamerules, Map<String, String> serverPropertyKeys, List<String> warnings) {
        this.gamerulesSection = gamerulesSection;
        this.relaySection = relaySection;
        this.gameplaySection = gameplaySection;
        this.gameOptionsSection = gameOptionsSection;
        this.serverPropertiesSection = serverPropertiesSection;
        this.gamerules = gamerules;
        this.serverPropertyKeys = serverPropertyKeys;
        this.warnings = warnings;
    }

    /** 从资源读取器加载五项预设（永不抛异常；失败类别记录在 {@link Section#message()}）。 */
    public static GameplayDefaultsPreset load(ResourceReader reader) {
        List<String> warnings = new ArrayList<>();

        Section gamerulesSection = new Section(GAMERULES, State.MISSING, null, "未加载", 0);
        GamerulePreset gamerules = null;
        String gamerulesText = safeRead(reader, GAMERULES, warnings);
        if (gamerulesText == null) {
            gamerulesSection = new Section(GAMERULES, State.MISSING, null,
                    "资源缺失 " + RESOURCE_DIR + GAMERULES, 0);
        } else if (gamerulesText.isBlank()) {
            gamerulesSection = new Section(GAMERULES, State.EMPTY, null, "资源为空", 0);
        } else {
            try {
                gamerules = GamerulePreset.parse(gamerulesText);
                gamerulesSection = new Section(GAMERULES, State.OK, gamerulesText,
                        gamerules.describe(), gamerules.size());
            } catch (IllegalArgumentException e) {
                gamerulesSection = new Section(GAMERULES, State.INVALID, gamerulesText,
                        "非法预设：" + e.getMessage(), 0);
            }
        }

        Section relaySection = jsonSection("relay-survival.json", RELAY, reader, warnings,
                required -> requireKey(required, "baseTurnSeconds", "relay 回合时长"));
        Section gameplaySection = jsonSection("infinity-gameplay.json", GAMEPLAY, reader, warnings,
                root -> {
                    JsonObject relay = object(root, "relay");
                    if (relay == null || !relay.has("soloTurnSeconds")) {
                        throw new IllegalArgumentException("缺少 relay.soloTurnSeconds");
                    }
                    if (!relay.get("soloTurnSeconds").isJsonPrimitive()
                            || !relay.get("soloTurnSeconds").getAsJsonPrimitive().isNumber()) {
                        throw new IllegalArgumentException("relay.soloTurnSeconds 必须是数字");
                    }
                    JsonObject recipeBook = object(root, "recipeBook");
                    if (recipeBook == null) {
                        warnings.add("infinity-gameplay.json 缺少 recipeBook 段");
                    }
                });
        Section gameOptionsSection = jsonSection("game-options.json", GAME_OPTIONS, reader, warnings,
                root -> {
                    if (!root.has("winCondition") || !root.has("cards")) {
                        throw new IllegalArgumentException("缺少 winCondition / cards");
                    }
                });

        Section serverPropertiesSection;
        Map<String, String> serverPropertyKeys = null;
        String propsText = safeRead(reader, SERVER_PROPERTIES, warnings);
        if (propsText == null) {
            serverPropertiesSection = new Section(SERVER_PROPERTIES, State.MISSING, null,
                    "资源缺失 " + RESOURCE_DIR + SERVER_PROPERTIES, 0);
        } else if (propsText.isBlank()) {
            serverPropertiesSection = new Section(SERVER_PROPERTIES, State.EMPTY, null, "资源为空", 0);
        } else {
            try {
                Map<String, String> raw = PropertiesMerge.parsePreset(propsText);
                if (raw.isEmpty()) {
                    throw new IllegalArgumentException("没有可解析的 key=value");
                }
                PropertiesMerge.Sanitized sanitized = PropertiesMerge.sanitizePreset(raw);
                serverPropertyKeys = sanitized.keys();
                if (!sanitized.skippedHostKeys().isEmpty()) {
                    warnings.add("server.properties 预设里含 host/secret 键，已在加载时剔除: "
                            + sanitized.skippedHostKeys());
                }
                serverPropertiesSection = new Section(SERVER_PROPERTIES, State.OK, propsText,
                        "公开 gameplay 键 " + serverPropertyKeys.size() + " 个", serverPropertyKeys.size());
            } catch (IllegalArgumentException e) {
                serverPropertiesSection = new Section(SERVER_PROPERTIES, State.INVALID, propsText,
                        "非法预设：" + e.getMessage(), 0);
            }
        }

        return new GameplayDefaultsPreset(gamerulesSection, relaySection, gameplaySection,
                gameOptionsSection, serverPropertiesSection, gamerules, serverPropertyKeys, warnings);
    }

    private static Section jsonSection(String label, String resource, ResourceReader reader,
            List<String> warnings, JsonValidator validator) {
        String text = safeRead(reader, resource, warnings);
        if (text == null) {
            return new Section(label, State.MISSING, null, "资源缺失 " + RESOURCE_DIR + resource, 0);
        }
        if (text.isBlank()) {
            return new Section(label, State.EMPTY, null, "资源为空", 0);
        }
        try {
            JsonElement element = JsonParser.parseString(text);
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("顶层必须是 JSON 对象");
            }
            validator.validate(element.getAsJsonObject());
            return new Section(label, State.OK, text, "JSON 对象", element.getAsJsonObject().size());
        } catch (IllegalArgumentException e) {
            return new Section(label, State.INVALID, text, "非法预设：" + e.getMessage(), 0);
        } catch (RuntimeException e) {
            return new Section(label, State.INVALID, text, "非法 JSON：" + e.getMessage(), 0);
        }
    }

    private interface JsonValidator {
        void validate(JsonObject root);
    }

    private static void requireKey(JsonObject root, String key, String what) {
        if (!root.has(key)) {
            throw new IllegalArgumentException("缺少 " + what + "（" + key + "）");
        }
    }

    private static JsonObject object(JsonObject root, String name) {
        JsonElement element = root.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String safeRead(ResourceReader reader, String name, List<String> warnings) {
        try {
            return reader.read(name);
        } catch (IOException e) {
            warnings.add("读取 " + name + " 失败: " + e.getMessage());
            return null;
        } catch (RuntimeException e) {
            warnings.add("读取 " + name + " 异常: " + e);
            return null;
        }
    }

    public Section gamerulesSection() {
        return gamerulesSection;
    }

    public Section relaySection() {
        return relaySection;
    }

    public Section gameplaySection() {
        return gameplaySection;
    }

    public Section gameOptionsSection() {
        return gameOptionsSection;
    }

    public Section serverPropertiesSection() {
        return serverPropertiesSection;
    }

    /** 解析后的 gamerule 预设；资源缺失/非法时为 {@code null}。 */
    public GamerulePreset gamerules() {
        return gamerules;
    }

    /** 解析并剔除 host/secret 后的 server.properties 目标键；资源缺失/非法时为 {@code null}。 */
    public Map<String, String> serverPropertyKeys() {
        return serverPropertyKeys == null ? null : java.util.Collections.unmodifiableMap(serverPropertyKeys);
    }

    public List<String> warnings() {
        return java.util.Collections.unmodifiableList(warnings);
    }

    /** 是否至少有一类可用。 */
    public boolean hasAnyUsable() {
        return gamerulesSection.usable() || relaySection.usable() || gameplaySection.usable()
                || gameOptionsSection.usable() || serverPropertiesSection.usable();
    }

    /** 供 dry-run / 状态行使用的单行摘要。 */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append("预设来源：infinity-gameplay.jar 内 ").append(RESOURCE_DIR);
        append(sb, gamerulesSection);
        append(sb, relaySection);
        append(sb, gameplaySection);
        append(sb, gameOptionsSection);
        append(sb, serverPropertiesSection);
        if (!warnings.isEmpty()) {
            sb.append('\n').append("预设警告：").append(warnings);
        }
        return sb.toString();
    }

    private static void append(StringBuilder sb, Section section) {
        sb.append('\n').append("  ").append(section.name()).append("：").append(section.state());
        if (section.state() == State.OK) {
            sb.append('（').append(section.message()).append('）');
        } else {
            sb.append("（").append(section.message()).append('）');
        }
    }

    /** 便利方法：从 classloader 读取 jar 内资源（命令层使用）。 */
    public static ResourceReader classpathReader(Class<?> anchor) {
        return name -> {
            java.io.InputStream stream = anchor.getResourceAsStream("/" + RESOURCE_DIR + name);
            if (stream == null) {
                return null;
            }
            try (stream) {
                return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        };
    }

    /** 测试用：把「资源名 -> 文本」内存 map 包装成 reader（缺键返回 null）。 */
    public static ResourceReader mapReader(Map<String, String> resources) {
        return resources::get;
    }

    /** 便利构造：把若干文本按诊断顺序装进 LinkedHashMap（测试用）。 */
    public static Map<String, String> resourceMap(String... namesAndTexts) {
        if (namesAndTexts.length % 2 != 0) {
            throw new IllegalArgumentException("namesAndTexts 必须成对");
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < namesAndTexts.length; i += 2) {
            map.put(namesAndTexts[i], namesAndTexts[i + 1]);
        }
        return map;
    }
}
