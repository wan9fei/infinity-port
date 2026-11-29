package net.jhjack.gameplay.defaults;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.GameplayManager;
import net.jhjack.gameplay.bingo.BingoPoolGuard;
import net.jhjack.gameplay.relay.RelayBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 0.9.34 {@code /gameplay defaults} 的服务端实现：把五项静态预设一次性应用到
 * gamerule / relay 配置 / 本模组配置 / Bingo game-options / server.properties。
 *
 * <p>安全约定（任务要求）：
 *
 * <ul>
 *   <li>所有写入先备份 {@code <file>.bak-gameplay-defaults-<ts>}；</li>
 *   <li>{@code server.properties} 只合并公开 gameplay 键，保留未知键与 host/secret；</li>
 *   <li>注册在命令树的 op 门内；重复执行幂等（第二次 changed=0）；</li>
 *   <li>每个类别独立 try/catch，失败只影响该类别，绝不崩服；</li>
 *   <li>{@code dry-run} 只计算差异，不写文件 / 不改 gamerule / 不 reload；</li>
 *   <li>不写 40KB 的 {@code infinity.properties}（由 {@code GameplayPreLaunch} 启动时注入）。</li>
 * </ul>
 *
 * <p>预设来源：26.3 专用服务器推荐配置（2026-11-26 只读快照）；User 要求的两处覆盖：
 * gamerule {@code fire_spread_radius_around_player=-1}（关火势蔓延，远程当前 128）与
 * {@code relay.soloTurnSeconds=300}（5 分钟，远程 600）。
 */
public final class GameplayDefaultsService {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    /** 本次运行的应用报告标题。 */
    private static final String TITLE =
            "gameplay 需求默认值应用完成（来源：26.3 服务器推荐配置（2026-11-26 快照））";

    private static final String RELAY_CONFIG_FILE = "relay-survival.json";
    private static final String GAMEPLAY_CONFIG_FILE = "infinity-gameplay.json";
    private static final String BINGO_OPTIONS_DIR = "yet-another-minecraft-bingo";
    private static final String BINGO_OPTIONS_FILE = "game-options.json";
    private static final String SERVER_PROPERTIES_FILE = "server.properties";

    private GameplayDefaultsService() {}

    /**
     * 应用（或 dry-run 预览）全部预设。
     *
     * @param server 服务端实例
     * @param dryRun true 时只读/只算差异，不做任何修改
     * @return 中文多行汇总（命令层逐行 [玩法] 发送，同时 INFO 记录全文）
     */
    public static String apply(MinecraftServer server, boolean dryRun) {
        if (server == null) {
            return "服务端尚未启动，无法应用配置预设。";
        }
        DefaultsReport report = new DefaultsReport(TITLE, dryRun);
        LocalDateTime now = LocalDateTime.now();
        String timestamp = BackupPaths.timestamp(now);
        List<Path> backups = new ArrayList<>();

        GameplayDefaultsPreset preset;
        try {
            preset = GameplayDefaultsPreset.load(
                    GameplayDefaultsPreset.classpathReader(GameplayDefaultsService.class));
        } catch (Throwable t) {
            LOG.warn("[gameplay] 读取配置预设资源失败: {}", t.toString(), t);
            return "读取配置预设资源失败：" + t;
        }

        for (String warning : preset.warnings()) {
            LOG.warn("[gameplay] 配置预设警告：{}", warning);
        }

        applyGamerules(server, preset, report, dryRun);
        applyRelay(server, preset, report, dryRun, timestamp, backups);
        applyGameplayConfig(server, preset, report, dryRun, timestamp, backups);
        applyBingoGameOptions(server, preset, report, dryRun, timestamp, backups);
        applyServerProperties(server, preset, report, dryRun, timestamp, backups);

        report.footer("主模组 infinity.properties：由 GameplayPreLaunch 启动时自动注入"
                + "（loot/biome/plan/bed 等），本命令不覆盖、不写 40KB 文件");
        if (!backups.isEmpty()) {
            report.footer("备份（后缀 .bak-gameplay-defaults-" + timestamp + "）："
                    + joinPaths(backups));
        } else if (!dryRun) {
            report.footer("备份：本次没有任何文件需要写入（全部已是预设值）");
        }
        for (String warning : preset.warnings()) {
            report.footer("预设警告：" + warning);
        }
        if (!preset.hasAnyUsable()) {
            report.footer("错误：五项预设资源全部缺失/非法，请检查 jar 内 "
                    + GameplayDefaultsPreset.RESOURCE_DIR);
        }

        String text = report.render();
        LOG.info("[gameplay] /gameplay defaults{}：{}", dryRun ? " dry-run" : "",
                text.replace('\n', ' '));
        return text;
    }

    // ------------------------------------------------------------------
    // 1) gamerules
    // ------------------------------------------------------------------

    private static void applyGamerules(MinecraftServer server, GameplayDefaultsPreset preset,
            DefaultsReport report, boolean dryRun) {
        GameplayDefaultsPreset.Section section = preset.gamerulesSection();
        GamerulePreset rules = preset.gamerules();
        if (!section.usable() || rules == null) {
            report.section(new DefaultsReport.Section("gamerules", 0, 0, 1, false,
                    List.of("预设不可用（" + section.state() + "）：" + section.message())));
            return;
        }
        int changed = 0;
        int unchanged = 0;
        int skipped = 0;
        int levels = 0;
        List<String> details = new ArrayList<>();
        List<String> levelDetails = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> currentOnly = new ArrayList<>();
        int fireSpreadApplied = 0;
        int keepInventoryApplied = 0;
        try {
            for (ServerLevel level : server.getAllLevels()) {
                levels++;
                Map<String, String> current = currentGamerules(level);
                GameruleDiff diff = GameruleDiff.diff(rules, current);
                missing.addAll(diff.missingInLevel());
                currentOnly.addAll(diff.currentOnly());
                if (dryRun) {
                    changed += diff.changed();
                    unchanged += diff.unchanged();
                    skipped += diff.missingInLevel().size();
                } else {
                    int applied = 0;
                    for (GameruleDiff.Change change : diff.changes()) {
                        if (applyGamerule(server, level, change.id(), change.desired())) {
                            applied++;
                            if ("fire_spread_radius_around_player".equals(change.id())) {
                                fireSpreadApplied++;
                            }
                            if ("keep_inventory".equals(change.id())) {
                                keepInventoryApplied++;
                            }
                        } else {
                            skipped++;
                            if (details.size() < 12) {
                                details.add("规则 " + change.id() + " 在本 level 应用失败（值 "
                                        + change.desired() + "）");
                            }
                        }
                    }
                    changed += applied;
                    unchanged += diff.unchanged();
                    skipped += diff.missingInLevel().size();
                }
                levelDetails.add(level.dimension().identifier() + " changed=" + diff.changed()
                        + " unchanged=" + diff.unchanged() + " missing="
                        + diff.missingInLevel().size());
            }
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 gamerule 预设失败: {}", t.toString(), t);
            report.section(new DefaultsReport.Section("gamerules", changed, unchanged,
                    skipped + 1, false, List.of("应用异常：" + t)));
            return;
        }

        if (levels == 0) {
            skipped++;
            details.add("服务端没有任何 level（尚未加载世界）");
        } else {
            details.add("世界数=" + levels + "，预设 " + rules.size() + " 条（" + rules.describe()
                    + "）");
            details.add("逐世界：" + joinSemi(levelDetails));
            details.add("火势蔓延关闭：fire_spread_radius_around_player=-1"
                    + (dryRun ? "（待应用，dry-run）"
                            : fireSpreadApplied > 0
                                    ? "（已应用到 " + fireSpreadApplied + " 个世界）"
                                    : "（所有世界已是该值）"));
            details.add("死亡不掉落：keep_inventory=true"
                    + (dryRun ? "（待应用，dry-run）"
                            : keepInventoryApplied > 0
                                    ? "（已应用到 " + keepInventoryApplied + " 个世界）"
                                    : "（所有世界已是该值）"));
            if (!missing.isEmpty()) {
                details.add("预设规则在当前版本/level 不可用（skipped）：" + joinSemi(unique(missing)));
            }
            if (!currentOnly.isEmpty()) {
                details.add("当前有、预设未覆盖的规则（保持不动）：" + joinSemi(unique(currentOnly)));
            }
        }
        report.section(new DefaultsReport.Section("gamerules（全部世界）", changed, unchanged,
                skipped, false, details));
    }

    /** 某个 level 的当前 gamerule 规范值（id -> getAsString）。 */
    private static Map<String, String> currentGamerules(ServerLevel level) {
        Map<String, String> values = new LinkedHashMap<>();
        GameRules rules = level.getGameRules();
        try {
            rules.availableRules().forEach(rule -> {
                try {
                    String text = gameruleAsString(rules, rule);
                    if (text != null) {
                        values.put(rule.id(), text);
                    }
                } catch (Throwable t) {
                    LOG.debug("[gameplay] 读取 gamerule {} 失败: {}", rule.id(), t.toString());
                }
            });
        } catch (Throwable t) {
            LOG.warn("[gameplay] 枚举 gamerule 失败: {}", t.toString());
        }
        return values;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String gameruleAsString(GameRules rules, GameRule<?> rule) {
        return rules.getAsString((GameRule) rule);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean applyGamerule(MinecraftServer server, ServerLevel level, String id,
            String serialized) {
        try {
            GameRules rules = level.getGameRules();
            GameRule<?> target = null;
            for (GameRule<?> rule : rules.availableRules().toList()) {
                if (id.equals(rule.id())) {
                    target = rule;
                    break;
                }
            }
            if (target == null) {
                LOG.warn("[gameplay] gamerule {} 在当前 level {} 不可用，跳过", id,
                        level.dimension().identifier());
                return false;
            }
            Object value = target.deserialize(serialized).result().orElse(null);
            if (value == null) {
                LOG.warn("[gameplay] gamerule {} 的值 {} 无法反序列化，跳过", id, serialized);
                return false;
            }
            rules.set((GameRule) target, value, server);
            return true;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 gamerule {}={} 失败: {}", id, serialized, t.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------
    // 2) relay-survival.json
    // ------------------------------------------------------------------

    private static void applyRelay(MinecraftServer server, GameplayDefaultsPreset preset,
            DefaultsReport report, boolean dryRun, String timestamp, List<Path> backups) {
        GameplayDefaultsPreset.Section section = preset.relaySection();
        if (!section.usable()) {
            report.section(new DefaultsReport.Section("relay 配置", 0, 0, 1, false,
                    List.of("预设不可用（" + section.state() + "）：" + section.message())));
            return;
        }
        Path path = FabricLoader.getInstance().getConfigDir().resolve(RELAY_CONFIG_FILE);
        try {
            JsonObject presetJson = JsonMerge.parse(section.text());
            List<String> filteredKeys = new ArrayList<>();
            JsonObject effectivePreset = presetJson;
            if (RelayBridge.isAvailable()) {
                effectivePreset = filterKeysKnownToRelay(presetJson, filteredKeys);
            }
            String existingText = readText(path);
            JsonObject existing = JsonMerge.tryParse(existingText);
            if (existingText != null && !existingText.isBlank() && existing == null) {
                report.section(new DefaultsReport.Section("relay 配置", 0, 0, 1, false,
                        List.of("现有 " + path + " 不是合法 JSON，已跳过（避免破坏；可先手动修复）")));
                return;
            }
            JsonMerge.Result merged = JsonMerge.merge(existing, effectivePreset);
            int changed = merged.changed() + merged.added();
            int unchanged = merged.unchanged();
            int skipped = filteredKeys.size();

            List<String> details = new ArrayList<>();
            details.add("文件：" + path);
            if (changed > 0) {
                details.add("差异键：" + joinSemi(limit(merged.changedPaths(), 12))
                        + (merged.added() > 0 ? "；新增 " + merged.added() + " 个" : ""));
            }
            if (merged.added() > 0) {
                details.add("新增键：" + joinSemi(limit(merged.addedPaths(), 12)));
            }
            if (!filteredKeys.isEmpty()) {
                details.add("当前 relay 版本不认识、已跳过（避免 reload 后丢键破坏幂等）："
                        + joinSemi(limit(filteredKeys, 12)));
            }
            if (!effectivePreset.has("baseTurnSeconds")) {
                details.add("警告：预设缺少 baseTurnSeconds（relay 回合可能仍是旧值）");
            } else {
                details.add("接力回合 baseTurnSeconds="
                        + effectivePreset.get("baseTurnSeconds").getAsInt() + "（5 分钟）");
            }
            boolean restartRequired = false;
            if (changed > 0 && !dryRun) {
                Path backup = backupThenWrite(path, JsonMerge.render(merged.merged()), timestamp,
                        backups);
                details.add("已写入" + (backup != null ? "（备份 " + backup.getFileName() + "）" : ""));
            } else if (dryRun) {
                details.add("dry-run：不写文件");
            } else {
                details.add("文件已是预设值，未写入");
            }

            if (changed > 0 && !dryRun) {
                if (RelayBridge.isAvailable() && RelayBridge.hasCommand(server)) {
                    int result = RelayBridge.executeCommand("relay reload");
                    if (result > 0) {
                        details.add("/relay reload 成功（result=" + result + "）");
                    } else {
                        restartRequired = true;
                        details.add("/relay reload 失败（result=" + result
                                + "）；文件已写入，需重启或手动 /relay reload");
                    }
                } else if (RelayBridge.isAvailable()) {
                    restartRequired = true;
                    details.add("未找到 /relay 命令树，无法热重载（文件已写入）");
                } else {
                    details.add("未安装 relay-survival：只写文件，不执行 /relay reload（next 启动生效）");
                }
            } else if (!dryRun) {
                details.add("无需 /relay reload（文件无变化）");
            }
            report.section(new DefaultsReport.Section("relay 配置", changed, unchanged, skipped,
                    restartRequired, details));
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 relay 配置预设失败: {}", t.toString(), t);
            report.section(new DefaultsReport.Section("relay 配置", 0, 0, 1, true,
                    List.of("应用异常（文件可能未写）：" + t)));
        }
    }

    /**
     * 只保留当前 relay 版本 {@code RelayConfig} 类声明的字段（防止旧 relay 的
     * {@code load()} 在 reload 后重写文件时丢掉不认识的键，导致第二次执行 changed≠0）。
     */
    private static JsonObject filterKeysKnownToRelay(JsonObject preset, List<String> filteredKeys) {
        try {
            Class<?> configClass = Class.forName("com.jhjack.relay.RelayConfig", false,
                    Thread.currentThread().getContextClassLoader());
            Set<String> known = new LinkedHashSet<>();
            for (java.lang.reflect.Field field : configClass.getFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    known.add(field.getName());
                }
            }
            if (known.isEmpty()) {
                return preset;
            }
            JsonObject filtered = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : preset.entrySet()) {
                if (known.contains(entry.getKey())) {
                    filtered.add(entry.getKey(), entry.getValue());
                } else {
                    filteredKeys.add(entry.getKey());
                }
            }
            return filtered;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 无法 introspection relay 配置字段（使用完整预设）: {}", t.toString());
            return preset;
        }
    }

    // ------------------------------------------------------------------
    // 3) infinity-gameplay.json
    // ------------------------------------------------------------------

    private static void applyGameplayConfig(MinecraftServer server, GameplayDefaultsPreset preset,
            DefaultsReport report, boolean dryRun, String timestamp, List<Path> backups) {
        GameplayDefaultsPreset.Section section = preset.gameplaySection();
        if (!section.usable()) {
            report.section(new DefaultsReport.Section("gameplay 配置", 0, 0, 1, true,
                    List.of("预设不可用（" + section.state() + "）：" + section.message())));
            return;
        }
        Path path = FabricLoader.getInstance().getConfigDir().resolve(GAMEPLAY_CONFIG_FILE);
        try {
            JsonObject presetJson = JsonMerge.parse(section.text());
            String existingText = readText(path);
            JsonObject existing = JsonMerge.tryParse(existingText);
            if (existingText != null && !existingText.isBlank() && existing == null) {
                report.section(new DefaultsReport.Section("gameplay 配置", 0, 0, 1, true,
                        List.of("现有 " + path + " 不是合法 JSON，已跳过（避免破坏）")));
                return;
            }
            JsonMerge.Result merged = JsonMerge.merge(existing, presetJson);
            int changed = merged.changed() + merged.added();
            int unchanged = merged.unchanged();
            List<String> details = new ArrayList<>();
            details.add("文件：" + path);
            if (changed > 0) {
                details.add("差异键：" + joinSemi(limit(merged.changedPaths(), 12)));
            }
            if (merged.added() > 0) {
                details.add("新增键：" + joinSemi(limit(merged.addedPaths(), 12)));
            }
            details.add("关键值：relay.soloTurnSeconds="
                    + intAt(presetJson, "relay", "soloTurnSeconds", -1)
                    + "（5 分钟；远程为 600，本预设按用户要求改为 300）；"
                    + "recipeBook.unlockAllOnGameStart="
                    + boolAt(presetJson, "recipeBook", "unlockAllOnGameStart", false)
                    + "，unlockAllForLateJoiners="
                    + boolAt(presetJson, "recipeBook", "unlockAllForLateJoiners", false));
            if (changed > 0 && !dryRun) {
                Path backup = backupThenWrite(path, JsonMerge.render(merged.merged()), timestamp,
                        backups);
                details.add("已写入" + (backup != null ? "（备份 " + backup.getFileName() + "）" : ""));
            } else if (dryRun) {
                details.add("dry-run：不写文件、不 reload");
            } else {
                details.add("文件已是预设值，未写入");
            }

            if (!dryRun) {
                if (changed > 0) {
                    try {
                        GameplayManager.get().reload();
                        details.add("已调用 GameplayManager.reload() 使内存配置生效");
                    } catch (Throwable t) {
                        details.add("重载内存配置失败（文件已写入，next /gameplay reload 生效）：" + t);
                    }
                }
                GameplayConfig live = GameplayManager.get().config();
                if (live == null || live.relay == null) {
                    details.add("无法读取内存 relay 段");
                } else {
                    details.add("内存值确认：relay.soloTurnSeconds=" + live.relay.soloTurnSeconds
                            + "，recipeBook.unlockAllOnGameStart="
                            + (live.recipeBook != null && live.recipeBook.unlockAllOnGameStart));
                }
            }
            report.section(new DefaultsReport.Section("gameplay 配置", changed, unchanged, 0, false,
                    details));
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 gameplay 配置预设失败: {}", t.toString(), t);
            report.section(new DefaultsReport.Section("gameplay 配置", 0, 0, 1, true,
                    List.of("应用异常（文件可能未写）：" + t)));
        }
    }

    // ------------------------------------------------------------------
    // 4) Bingo game-options.json + 立即套用
    // ------------------------------------------------------------------

    private static void applyBingoGameOptions(MinecraftServer server, GameplayDefaultsPreset preset,
            DefaultsReport report, boolean dryRun, String timestamp, List<Path> backups) {
        GameplayDefaultsPreset.Section section = preset.gameOptionsSection();
        Path path = FabricLoader.getInstance().getConfigDir()
                .resolve(BINGO_OPTIONS_DIR).resolve(BINGO_OPTIONS_FILE);
        boolean bingoInstalled = isBingoInstalled(server);
        List<String> details = new ArrayList<>();
        if (!section.usable()) {
            report.section(new DefaultsReport.Section("Bingo game-options", 0, 0, 1, true,
                    List.of("预设不可用（" + section.state() + "）：" + section.message())));
            return;
        }
        try {
            JsonObject presetJson = JsonMerge.parse(section.text());
            String existingText = readText(path);
            JsonObject existing = JsonMerge.tryParse(existingText);
            if (existingText != null && !existingText.isBlank() && existing == null) {
                report.section(new DefaultsReport.Section("Bingo game-options", 0, 0, 1, true,
                        List.of("现有 " + path + " 不是合法 JSON，已跳过（避免破坏）")));
                return;
            }
            JsonMerge.Result merged = JsonMerge.merge(existing, presetJson);
            int changed = merged.changed() + merged.added();
            int unchanged = merged.unchanged();
            details.add("文件：" + path);
            if (changed > 0) {
                details.add("差异键：" + joinSemi(limit(merged.changedPaths(), 12)));
            }
            if (merged.added() > 0) {
                details.add("新增键：" + joinSemi(limit(merged.addedPaths(), 12)));
            }
            if (changed > 0 && !dryRun) {
                Path backup = backupThenWrite(path, JsonMerge.render(merged.merged()), timestamp,
                        backups);
                details.add("已写入" + (backup != null ? "（备份 " + backup.getFileName() + "）" : ""));
            } else if (dryRun) {
                details.add("dry-run：不写文件");
            } else {
                details.add("文件已是预设值，未写入");
            }
            details.add("预设要点：winCondition=cards:"
                    + intAt(presetJson, "winCondition", "cards", -1)
                    + "，goal=" + goalText(presetJson)
                    + "，itemFilter=" + stringAt(presetJson, "cards", 0, "itemFilter")
                    + "，difficulty=" + arrayText(presetJson, "cards", 0, "itemDistribution")
                    + "，isKeepInventory=" + boolTop(presetJson, "isKeepInventory", false)
                    + "，isPvpEnabled=" + boolTop(presetJson, "isPvpEnabled", false));

            int skipped = 0;
            if (dryRun) {
                details.add("dry-run：不调用 Bingo 命令/内存 setter");
            } else if (!bingoInstalled) {
                skipped++;
                details.add("未安装 Yet Another Bingo：只写文件；filter/difficulty/goal/winCondition"
                        + " 即时套用跳过（安装后重启加载）");
            } else {
                // (a) 通过现有 BingoPoolGuard 立即套用 filter / difficulty / cardGoal / winCondition。
                try {
                    String guardResult = BingoPoolGuard.applyNow(server, GameplayManager.get().config());
                    for (String line : guardResult.split("\n")) {
                        if (!line.isBlank()) {
                            details.add("BingoPoolGuard：" + line);
                        }
                    }
                } catch (Throwable t) {
                    skipped++;
                    details.add("BingoPoolGuard.applyNow() 失败（重启后由守卫重试）：" + t);
                }
                // (b) 通过 Bingo 公共 API（IBingoApi#options → IOptionsService）把其余可即时生效的
                //     game-options 键写进内存，避免服务器正常关闭时 ScopeManager.writeOptions 把
                //     旧内存值写回文件、导致预设丢失/第二次执行 changed≠0。
                try {
                    details.add(applyBingoMemoryOptions(presetJson));
                } catch (Throwable t) {
                    skipped++;
                    details.add("Bingo 内存选项即时套用失败（文件已写入，重启后生效）：" + t);
                }
            }
            boolean restartRequired = changed > 0 && !bingoInstalled;
            report.section(new DefaultsReport.Section("Bingo game-options", changed, unchanged,
                    skipped, restartRequired, details));
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 Bingo game-options 预设失败: {}", t.toString(), t);
            report.section(new DefaultsReport.Section("Bingo game-options", 0, 0, 1, true,
                    List.of("应用异常（文件可能未写）：" + t)));
        }
    }

    private static boolean isBingoInstalled(MinecraftServer server) {
        try {
            return server.getCommands().getDispatcher().getRoot().getChild("bingo") != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 反射 Bingo 公共 API，把 game-options 里可即时生效的键写进内存 options。 */
    private static String applyBingoMemoryOptions(JsonObject gameOptions) {
        try {
            Class<?> apiClass = Class.forName("me.jfenn.bingo.api.BingoApi");
            Object api = null;
            try {
                api = apiClass.getMethod("getINSTANCE").invoke(null);
            } catch (NoSuchMethodException ignored) {
                // Kotlin object 也可能只有静态字段 INSTANCE。
            }
            if (api == null) {
                try {
                    api = apiClass.getField("INSTANCE").get(null);
                } catch (NoSuchFieldException ignored) {
                    // fall through
                }
            }
            if (api == null) {
                return "Bingo 内存选项：BingoApi 未就绪（pregame scope 尚未建立），跳过（重启/新局生效）";
            }
            Class<?> apiIface = Class.forName("me.jfenn.bingo.api.IBingoApi");
            Object options = apiIface.getMethod("getOptions").invoke(api);
            if (options == null) {
                return "Bingo 内存选项：IBingoApi#getOptions() 返回 null，跳过（重启/新局生效）";
            }
            Class<?> optionsIface = Class.forName("me.jfenn.bingo.api.options.IOptionsService");
            int applied = 0;
            List<String> failures = new ArrayList<>();

            applied += setBoolean(options, optionsIface, "setKeepInventory",
                    boolTop(gameOptions, "isKeepInventory", false), failures);
            applied += setBoolean(options, optionsIface, "setPvpEnabled",
                    boolTop(gameOptions, "isPvpEnabled", false), failures);
            applied += setBoolean(options, optionsIface, "setUnlockRecipes",
                    boolTop(gameOptions, "isUnlockRecipes", false), failures);
            applied += setBoolean(options, optionsIface, "setElytra",
                    boolTop(gameOptions, "isElytra", false), failures);
            applied += setBoolean(options, optionsIface, "setNightVision",
                    boolTop(gameOptions, "isNightVision", false), failures);
            applied += setBoolean(options, optionsIface, "setShowPreviewCard",
                    boolTop(gameOptions, "showPreviewCard", false), failures);
            applied += setBoolean(options, optionsIface, "setPlayerKit",
                    boolTop(gameOptions, "isPlayerKit", false), failures);
            applied += setBoolean(options, optionsIface, "setTeamKit",
                    boolTop(gameOptions, "isTeamKit", false), failures);
            applied += setInt(options, optionsIface, "setSpawnDistance",
                    intTop(gameOptions, "spawnDistance", -1), failures);
            String spawnDimension = topString(gameOptions, "spawnDimension", "");
            if (!spawnDimension.isBlank()) {
                applied += setString(options, optionsIface, "setSpawnDimension", spawnDimension,
                        failures);
            }
            applied += setEnum(options, optionsIface, "setStalemateBehavior",
                    "me.jfenn.bingo.api.options.StalemateBehavior",
                    topString(gameOptions, "stalemateBehavior", ""), failures);
            String endWhenType = endWhenType(gameOptions);
            if (!endWhenType.isBlank()) {
                applied += setEndWhen(options, optionsIface, endWhenType, failures);
            }
            int cards = intAt(gameOptions, "winCondition", "cards", -1);
            if (cards >= 0) {
                applied += setWinConditionCards(options, optionsIface, cards, failures);
            }
            String summary = "Bingo 内存选项：已即时套用 " + applied + " 个键"
                    + "（isKeepInventory/keepInventory 等；避免正常关服时旧值写回文件）";
            if (!failures.isEmpty()) {
                summary += "；失败 " + failures.size() + "：" + joinSemi(limit(failures, 6));
            }
            return summary;
        } catch (Throwable t) {
            return "Bingo 内存选项：反射失败，跳过（文件已写入，重启后生效）：" + t;
        }
    }

    private static int setBoolean(Object target, Class<?> iface, String setter, boolean value,
            List<String> failures) {
        try {
            iface.getMethod(setter, boolean.class).invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add(setter + "=" + value + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    private static int setInt(Object target, Class<?> iface, String setter, int value,
            List<String> failures) {
        if (value < 0) {
            return 0;
        }
        try {
            iface.getMethod(setter, int.class).invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add(setter + "=" + value + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    private static int setString(Object target, Class<?> iface, String setter, String value,
            List<String> failures) {
        try {
            iface.getMethod(setter, String.class).invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add(setter + "=" + value + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    private static int setEnum(Object target, Class<?> iface, String setter, String enumClass,
            String enumValue, List<String> failures) {
        if (enumValue == null || enumValue.isBlank()) {
            return 0;
        }
        try {
            Class<?> type = Class.forName(enumClass);
            Object value = Enum.valueOf(type.asSubclass(Enum.class),
                    enumValue.toUpperCase(java.util.Locale.ROOT));
            iface.getMethod(setter, type).invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add(setter + "=" + enumValue + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    private static int setEndWhen(Object target, Class<?> iface, String type,
            List<String> failures) {
        try {
            Class<?> endWhenIface = Class.forName("me.jfenn.bingo.api.options.EndWhen");
            Class<?> implClass = Class.forName("me.jfenn.bingo.api.options.EndWhen$"
                    + simplifyEndWhenType(type));
            Object value = implClass.getField("INSTANCE").get(null);
            iface.getMethod("setEndGameWhen", endWhenIface).invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add("setEndGameWhen=" + type + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    /** first_win -> FirstWin / all_win -> AllWin。 */
    private static String simplifyEndWhenType(String type) {
        if (type == null || type.isBlank()) {
            return "FirstWin";
        }
        String normalized = type.trim().toLowerCase(java.util.Locale.ROOT);
        if ("first_win".equals(normalized) || "first".equals(normalized)) {
            return "FirstWin";
        }
        if ("all_win".equals(normalized)) {
            return "AllWin";
        }
        return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }

    private static int setWinConditionCards(Object target, Class<?> iface, int cards,
            List<String> failures) {
        try {
            Object value = Class.forName("me.jfenn.bingo.api.options.BingoWinCondition$Cards")
                    .getConstructor(int.class).newInstance(cards);
            iface.getMethod("setWinCondition",
                    Class.forName("me.jfenn.bingo.api.options.BingoWinCondition"))
                    .invoke(target, value);
            return 1;
        } catch (Throwable t) {
            failures.add("setWinCondition=cards:" + cards + " (" + t.getClass().getSimpleName() + ")");
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 5) server.properties
    // ------------------------------------------------------------------

    private static void applyServerProperties(MinecraftServer server, GameplayDefaultsPreset preset,
            DefaultsReport report, boolean dryRun, String timestamp, List<Path> backups) {
        GameplayDefaultsPreset.Section section = preset.serverPropertiesSection();
        Map<String, String> desired = preset.serverPropertyKeys();
        if (!section.usable() || desired == null) {
            report.section(new DefaultsReport.Section("server.properties", 0, 0, 1, false,
                    List.of("预设不可用（" + section.state() + "）：" + section.message())));
            return;
        }
        Path path;
        try {
            path = server.getServerDirectory().resolve(SERVER_PROPERTIES_FILE);
        } catch (Throwable t) {
            path = FabricLoader.getInstance().getGameDir().resolve(SERVER_PROPERTIES_FILE);
        }
        try {
            String existingText = readText(path);
            PropertiesMerge.Result merged = PropertiesMerge.merge(existingText, desired);
            int changed = merged.changed();
            int added = merged.added();
            int unchanged = merged.unchanged();
            List<String> details = new ArrayList<>();
            details.add("文件：" + path + "（只合并公开 gameplay 键，保留未知键/host/secret）");
            details.add("预设键数=" + desired.size() + "；changed=" + changed + "，added=" + added
                    + "，unchanged=" + unchanged);
            if (changed > 0 || added > 0) {
                if (!merged.changedKeys().isEmpty()) {
                    details.add("改值键：" + joinSemi(limit(merged.changedKeys(), 12)));
                }
                if (!merged.addedKeys().isEmpty()) {
                    details.add("新增键：" + joinSemi(limit(merged.addedKeys(), 12)));
                }
            }
            if (!merged.removedDuplicates().isEmpty()) {
                details.add("去重键（保留最后一条）："
                        + joinSemi(limit(merged.removedDuplicates(), 12)));
            }
            boolean changedAnything = merged.hasChanges();
            if (changedAnything && !dryRun) {
                Path backup = backupThenWrite(path, merged.text(), timestamp, backups);
                details.add("已写入" + (backup != null ? "（备份 " + backup.getFileName() + "）" : "")
                        + "；server.properties 无法热改，需重启生效");
            } else if (dryRun) {
                details.add("dry-run：不写文件（server.properties 需重启生效）");
            } else {
                details.add("文件已是预设值，未写入");
            }
            PropertiesMerge.Sanitized sanitized = PropertiesMerge.sanitizePreset(desired);
            int skipped = sanitized.skippedHostKeys().size();
            if (skipped > 0) {
                details.add("已剔除 host/secret 键：" + joinSemi(sanitized.skippedHostKeys()));
            }
            report.section(new DefaultsReport.Section("server.properties", changed + added,
                    unchanged, skipped, changedAnything, details));
        } catch (Throwable t) {
            LOG.warn("[gameplay] 应用 server.properties 预设失败: {}", t.toString(), t);
            report.section(new DefaultsReport.Section("server.properties", 0, 0, 1, true,
                    List.of("应用异常（文件可能未写）：" + t)));
        }
    }

    // ------------------------------------------------------------------
    // helpers: IO / JSON / 文本
    // ------------------------------------------------------------------

    private static String readText(Path path) {
        try {
            if (path == null || !Files.exists(path)) {
                return null;
            }
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("[gameplay] 读取 {} 失败: {}", path, e.toString());
            return null;
        }
    }

    /**
     * 备份现有文件后原子写入。返回备份路径（文件原本不存在时返回 {@code null}）。
     *
     * <p>备份/写入任何一步失败都抛出 {@link IOException}，由调用方的 try/catch 报告 skipped。
     */
    private static Path backupThenWrite(Path path, String text, String timestamp, List<Path> backups)
            throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path backup = null;
        if (Files.exists(path)) {
            backup = BackupPaths.uniqueBackupPath(path, timestamp, Files::exists);
            Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            backups.add(backup);
        }
        Path temp = path.resolveSibling(path.getFileName() + ".tmp-gameplay-defaults");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
        return backup;
    }

    private static boolean boolAt(JsonObject root, String section, String key, boolean fallback) {
        JsonObject object = objectAt(root, section);
        if (object == null || !object.has(key) || !object.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return object.get(key).getAsBoolean();
    }

    private static boolean boolTop(JsonObject root, String key, boolean fallback) {
        if (root == null || !root.has(key) || !root.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return root.get(key).getAsBoolean();
    }

    private static int intAt(JsonObject root, String section, String key, int fallback) {
        JsonObject object = objectAt(root, section);
        if (object == null || !object.has(key) || !object.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return object.get(key).getAsInt();
    }

    private static int intTop(JsonObject root, String key, int fallback) {
        if (root == null || !root.has(key) || !root.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return root.get(key).getAsInt();
    }

    private static String topString(JsonObject root, String key, String fallback) {
        if (root == null || !root.has(key) || !root.get(key).isJsonPrimitive()) {
            return fallback;
        }
        return root.get(key).getAsString();
    }

    private static JsonObject objectAt(JsonObject root, String key) {
        if (root == null || !root.has(key)) {
            return null;
        }
        JsonElement element = root.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static String stringAt(JsonObject root, String arrayKey, int index, String field) {
        try {
            JsonObject item = root.getAsJsonArray(arrayKey).get(index).getAsJsonObject();
            return item.has(field) ? item.get(field).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String arrayText(JsonObject root, String arrayKey, int index, String field) {
        try {
            return root.getAsJsonArray(arrayKey).get(index).getAsJsonObject().get(field).toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String goalText(JsonObject root) {
        try {
            JsonObject goal = root.getAsJsonArray("cards").get(0).getAsJsonObject()
                    .getAsJsonObject("goal");
            String type = goal.get("type").getAsString();
            if (goal.has(type)) {
                return type + ":" + goal.get(type).getAsInt();
            }
            return type;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String endWhenType(JsonObject root) {
        try {
            return root.getAsJsonObject("endGameWhen").get("type").getAsString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static List<String> limit(List<String> values, int max) {
        if (values == null) {
            return List.of();
        }
        if (values.size() <= max) {
            return values;
        }
        List<String> out = new ArrayList<>(values.subList(0, max));
        out.add("…共 " + values.size() + " 项");
        return out;
    }

    private static List<String> unique(List<String> values) {
        return new ArrayList<>(new LinkedHashSet<>(values));
    }

    private static String joinSemi(List<String> values) {
        return values == null ? "" : String.join("；", values);
    }

    private static String joinPaths(List<Path> paths) {
        List<String> names = new ArrayList<>();
        for (Path path : paths) {
            names.add(path.getFileName() == null ? path.toString() : path.getFileName().toString());
        }
        return String.join("，", names);
    }
}
