package net.jhjack.gameplay;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.slf4j.LoggerFactory;

/**
 * {@code preLaunch} 入口：在 Bingo 读取自己的配置<b>之前</b>改写它的 {@code config.json}，
 * 从而在不加 mixin 的前提下：
 *
 * <ol>
 *   <li>隐藏标题界面的「BINGO!」快捷开始按钮 —— Bingo 客户端用
 *       {@code config.client.showQuickStartButton} 决定是否加按钮，默认 true；</li>
 *   <li>把新玩家/无 DB 记录玩家的默认 {@code server.defaultPlayerSettings.hideLobbyPrompt}
 *       设为 true —— 进服不再弹「Bingo 正在受限生存模式运行」提示。</li>
 * </ol>
 *
 * <p><b>本类绝不引用任何 {@code net.minecraft.*} 类型</b>：preLaunch 阶段 Minecraft 类还没加载，
 * 只允许 FabricLoader / 文件 IO / 正则。也不加载 {@link GameplayConfig}，避免 Gson 依赖时序问题，
 * 因此直接对 {@code config/infinity-gameplay.json} 的文本做简单正则读取（键缺失 = 默认 true）。
 *
 * <p>文件修改策略：只做「值替换」的简单字符串改写，保留 Bingo 配置里的 {@code //} 注释与缩进；
 * 内容无变化时不写盘。配置不存在时从 jar 资源 {@code /infinity/bingo-config-template.json} 写一份
 * 默认模板（与 Bingo 2.15.1 的 config 格式兼容，{@code "version": 32}）。
 *
 * <p>此外把 {@code game-options.json} 里旧的 {@code "itemDistribution": [0, 0, 0, 0, 25]}
 * 改成 {@code [0, 0, 0, 0, 25]}（只是持久化默认；每局 PREGAME 的 {@code /bingo difficulty} 仍会再设一次）。
 *
 * <p>所有异常都吞掉并记录（早期日志不可用时退回 {@code System.out}），<b>绝不因为补丁失败阻止游戏启动</b>。
 */
public final class GameplayPreLaunch implements PreLaunchEntrypoint {

    /** 本模组 mod id（用于日志）。 */
    public static final String MOD_ID = "infinity-gameplay";

    /** Bingo 的 mod id。 */
    public static final String BINGO_MOD_ID = "yet-another-minecraft-bingo";

    /** 主模组 id（infinity）。 */
    public static final String INFINITY_MOD_ID = "infinity";

    /** relay-survival 的 mod id。 */
    public static final String RELAY_MOD_ID = "relay_survival";

    /** relay-survival 的配置文件（相对 config 目录）。 */
    private static final String RELAY_CONFIG_FILE = "relay-survival.json";

    /**
     * relay-survival 1.44.1 新增的 Bingo 旁观牵引开关：{@code false} = 不把旁观者拴回本队接力者。
     * gameplay 装载时默认把它设为 {@code false}，这样旁观者可以去观战另一队的接力者。
     */
    private static final String BINGO_LEASH_SPECTATORS_KEY = "bingoLeashSpectators";

    /** 主模组配置文件（相对 config 目录）。 */
    private static final String INFINITY_CONFIG_FILE = "infinity.properties";

    /**
     * 主模组新增的配置键：随机维度里床/重生锚能否设置重生点（主模组默认 false = 忠实 20w14，
     * 床会爆炸、重生锚不工作）。gameplay 装载时默认把它打开（{@code mainmod.enableBedAndAnchorRespawn}）。
     */
    private static final String BED_AND_ANCHOR_RESPAWN_KEY = "bedAndAnchorRespawn";

    /** 对应主模组的系统属性（优先级高于配置文件）。 */
    private static final String BED_AND_ANCHOR_RESPAWN_PROPERTY =
            "infinity." + BED_AND_ANCHOR_RESPAWN_KEY;

    /**
     * 主模组 M39 键：随机维度的战利品箱调换（主模组默认关闭，gameplay 默认开启）。
     * 见 {@code mod/docs/handover/28-loot-and-biome-defaults.md}。
     */
    private static final String MAIN_MOD_LOOT_CHEST_SWAP_KEY = "loot.chestSwap";
    private static final String MAIN_MOD_LOOT_CHEST_SWAP_PROPERTY =
            "infinity." + MAIN_MOD_LOOT_CHEST_SWAP_KEY;
    /** 主模组 M39 键：随机维度群系尺寸（块）；gameplay 默认更小 = 群系更密。 */
    private static final String MAIN_MOD_BIOME_SIZE_MIN_KEY = "biome.size.min";
    private static final String MAIN_MOD_BIOME_SIZE_MAX_KEY = "biome.size.max";
    private static final String MAIN_MOD_BIOME_SIZE_MIN_PROPERTY =
            "infinity." + MAIN_MOD_BIOME_SIZE_MIN_KEY;
    private static final String MAIN_MOD_BIOME_SIZE_MAX_PROPERTY =
            "infinity." + MAIN_MOD_BIOME_SIZE_MAX_KEY;
    /** gameplay 默认群系块尺寸范围（主模组默认 1024/1024 = 旧行为）。 */
    private static final String MAIN_MOD_BIOME_SIZE_MIN_VALUE = "256";
    private static final String MAIN_MOD_BIOME_SIZE_MAX_VALUE = "512";

    /**
     * 主模组 M40 键：奖励箱单物品调换（主模组默认关闭，gameplay 默认开启）。
     *
     * <p>M40 起 {@code loot.chestSwap} 的语义已经变成「只替换奖励箱（{@code BonusChestFeature}
     * 放置的 {@code chests/spawn_bonus_chest}），结构箱一律不动，且决策逐群系」。本键在
     * {@code loot.chestSwap} 之上再让「50% 的群系」的奖励箱变成内含单个随机物品的箱子
     * （单物品从生存可获得的全池抽，不抽该维度的方块子集）。
     */
    private static final String MAIN_MOD_LOOT_SINGLE_ITEM_KEY = "loot.singleItem";
    private static final String MAIN_MOD_LOOT_SINGLE_ITEM_PROPERTY =
            "infinity." + MAIN_MOD_LOOT_SINGLE_ITEM_KEY;
    /** 主模组 M40 键：单物品奖励箱命中的群系份额（千分比，默认 500 = 50%）。 */
    private static final String MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_KEY = "loot.singleItemBiomeShare";
    private static final String MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_PROPERTY =
            "infinity." + MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_KEY;
    /** gameplay 默认单物品奖励箱群系份额：50%。 */
    private static final String MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_VALUE = "500";

    /** 主模组堆叠样板结构池配置键（旧三项自动迁移到九项；用户自定义池原样保留）。 */
    private static final String MAIN_MOD_PACKED_POOL_KEY = "packed.structurePool";
    private static final String MAIN_MOD_PACKED_POOL_LEGACY =
            "trial_chambers,mineshaft,stronghold";
    private static final String MAIN_MOD_PACKED_POOL_VALUE =
            "trial_chambers,mineshaft,stronghold,fortress,bastion_remnant,ancient_city,"
                    + "end_city,mansion,monument";

    /**
     * Gameplay 新配置的样板权重合计 27。巨构占 2，普通虚空为 0，密集结构虚空独立保留 2。
     * 地表内的放大化概率由 plan.weight.amplified 单独决定。
     * 已启用加权模式的配置继续沿用管理员设置的各项有效权重。
     */
    private static final String[] MAIN_MOD_PLAN_DEFAULTS = {
            "plan.mode=weighted",
            "plan.weight.surface=6",
            "plan.weight.caves=6",
            "plan.weight.floating=6",
            "plan.weight.void=0",
            "plan.weight.flat=0",
            "plan.weight.noodle=3",
            "plan.weight.linePlane=2",
            "plan.weight.packed=2",
            "plan.weight.inverted=0",
            "plan.weight.megastructure=2",
    };

    private static final String PLAN_NOTE =
            "Gameplay 样板相对权重范围为 0 到 1000。零权重样板不参加随机抽取。";
    // Older builds appended this exact line to every entry. Keep all hand-written notes.
    private static final Pattern OLD_PLAN_NOTE = Pattern.compile("(?m)^" + Pattern.quote(
            "# M39b/M40 权重（gameplay 默认）：surface(+amplified)=caves=floating=2*noodle=3*void=3*lineplane，"
                    + "另加 packed void 权重 2；归一化 8 路 22/22/22/11/7/7/7（flat=0）。"
                    + "主模组需 plan.mode=weighted；改这里即可整体改比例") + "(\\R|\\z)");

    private static final String CONFIG_FILE = "infinity-gameplay.json";
    private static final String BINGO_DIR = "yet-another-minecraft-bingo";
    private static final String BINGO_CONFIG_FILE = "config.json";
    private static final String BINGO_GAME_OPTIONS_FILE = "game-options.json";
    private static final String TEMPLATE_RESOURCE = "/infinity/bingo-config-template.json";

    private static final Pattern QUICK_START_PATTERN =
            Pattern.compile("(\"showQuickStartButton\"\\s*:\\s*)(true|false)");
    private static final Pattern LOBBY_PROMPT_PATTERN =
            Pattern.compile("(\"hideLobbyPrompt\"\\s*:\\s*)(true|false)");
    private static final Pattern ITEM_DISTRIBUTION_PATTERN =
            Pattern.compile("\"itemDistribution\"\\s*:\\s*\\[[^\\]]*\\]");
    private static final Pattern ITEM_FILTER_PATTERN =
            Pattern.compile("\"itemFilter\"\\s*:\\s*\"[^\"]*\"");

    /** {@code "goal": { ... }}（Bingo game-options.json 里每个 card 的目标）。 */
    private static final Pattern CARD_GOAL_PATTERN =
            Pattern.compile("\"goal\"\\s*:\\s*\\{[^{}]*\\}");

    /** {@code "winCondition": { ... }}（打几张卡）。 */
    private static final Pattern WIN_CONDITION_PATTERN =
            Pattern.compile("\"winCondition\"\\s*:\\s*\\{[^{}]*\\}");

    /**
     * Bingo 的「结算纪念地图」开关。默认 true 时，每次 {@code GameService.end} 都会尝试给玩家
     * 生成一张纪念地图；Bingo 2.15.1 在 26.3 上这一步会抛
     * {@code UnsupportedTemporalTypeException: Unsupported field: HourOfDay}
     * （{@code MapItemService.createMementoMapItem} 对 {@code Instant} 用了带 HourOfDay 的
     * formatter），每次 {@code /relay stop} 都刷一条 ERROR。这里默认关掉。
     */
    private static final Pattern MEMENTO_PATTERN =
            Pattern.compile("(\"giveMementoInSurvival\"\\s*:\\s*)(true|false)");

    /** 0.4.0 默认卡池 filter（与 {@code GameplayConfig.DEFAULT_BINGO_FILTER} 保持一致）。 */
    private static final String DEFAULT_FILTER = GameplayConfig.DEFAULT_BINGO_FILTER;

    /** 0.4.0 默认卡面分布（S/A/B/C/D，每档抽几格）。 */
    private static final int[] DEFAULT_DISTRIBUTION = GameplayConfig.DEFAULT_ITEM_DISTRIBUTION;

    /** 0.7.0 及更早的默认分布（25 格全 D）；preLaunch 读到它时按新默认处理。 */
    private static final int[] LEGACY_DISTRIBUTION = {0, 0, 0, 0, 25};

    /** 0.8.0 的默认分布（B=8/C=2/D=15）；preLaunch 读到它时按新默认处理。 */
    private static final int[] LEGACY_DISTRIBUTION_V2 = {0, 0, 8, 2, 15};

    /** 0.9.0 早版默认分布（A=4/B=4）；铜系列独立成 S=1 后按新默认处理。 */
    private static final int[] LEGACY_DISTRIBUTION_V3 = {0, 4, 4, 2, 15};

    /** preLaunch 执行结果摘要（供 {@link GameplayMod} 启动日志展示）。 */
    private static volatile String status = "未执行（preLaunch 入口未运行）";

    /**
     * Fabric 的 {@code DefaultLanguageAdapter} 通过反射调用<b>无参构造器</b>创建入口实例，
     * 因此必须是 public（preLaunch 入口不支持静态方法/单例约定）。
     */
    public GameplayPreLaunch() {}

    /** preLaunch 补丁结果摘要（中文，一行）。 */
    public static String status() {
        return status;
    }

    @Override
    public void onPreLaunch() {
        try {
            status = patchAll();
        } catch (Throwable t) {
            status = "异常: " + t;
            logWarn("preLaunch 补丁异常（已忽略，不阻止启动）: " + t);
        }
        logInfo("preLaunch 补丁状态：" + status);
    }

    /** 执行全部补丁，返回结果摘要（不抛出异常）。 */
    static String patchAll() {
        FabricLoader loader = FabricLoader.getInstance();
        Path configDir = loader.getConfigDir();
        String gameplayJson = readText(configDir.resolve(CONFIG_FILE));

        StringBuilder summary = new StringBuilder();

        // ---- 0) 主模组：随机维度允许床/重生锚设置重生点（gameplay 装载时默认开启） ----
        boolean enableBedAndAnchor = readSwitch(gameplayJson, "enableBedAndAnchorRespawn", true);
        summary.append(patchInfinityBedRespawn(configDir, loader, enableBedAndAnchor));

        // Leave the Relay setting untouched unless the administrator explicitly opts in.
        boolean freeBingoSpectators = freeBingoSpectators(gameplayJson);
        summary.append(patchRelayBingoSpectators(configDir, loader, freeBingoSpectators));

        if (!loader.isModLoaded(BINGO_MOD_ID)) {
            summary.append("；未检测到 Yet Another Bingo，跳过 Bingo 配置");
            return summary.toString();
        }

        boolean hideQuickStartButton = readSwitch(gameplayJson, "hideQuickStartButton", true);
        boolean hideLobbyPrompt = readSwitch(gameplayJson, "hideLobbyPrompt", true);
        boolean applyCardDifficulty = readSwitch(gameplayJson, "applyCardDifficulty", true);
        boolean applyFilter = readSwitch(gameplayJson, "applyFilter", true);
        boolean applyCardGoal = readSwitch(gameplayJson, "applyCardGoal", true);

        summary.append("；Bingo 配置补丁：");
        summary.append("hideQuickStartButton=").append(hideQuickStartButton)
                .append("，hideLobbyPrompt=").append(hideLobbyPrompt);

        // ---- 1) Bingo 的 config.json（不存在时从 jar 模板写一份） ----
        Path bingoConfig = configDir.resolve(BINGO_DIR).resolve(BINGO_CONFIG_FILE);
        try {
            boolean created = false;
            if (!Files.exists(bingoConfig)) {
                created = copyTemplate(bingoConfig);
                if (created) {
                    summary.append("；config.json 不存在，已写入默认模板");
                } else {
                    summary.append("；config.json 不存在且模板写入失败");
                }
            }
            if (created || Files.exists(bingoConfig)) {
                String text = readText(bingoConfig);
                if (text != null) {
                    String patched = applySwitches(text, hideQuickStartButton, hideLobbyPrompt);
                    if (!patched.equals(text)) {
                        writeText(bingoConfig, patched);
                        summary.append("；已改写 ")
                                .append(!hideQuickStartButton ? "showQuickStartButton=false" : "")
                                .append(!hideQuickStartButton && !hideLobbyPrompt ? "、" : "")
                                .append(!hideLobbyPrompt ? "hideLobbyPrompt=true" : "")
                                .append("（保留注释/格式）");
                    } else if (!created) {
                        summary.append("；已是目标状态，无需修改");
                    }
                } else {
                    summary.append("；config.json 读取失败");
                }
            }
        } catch (Throwable t) {
            summary.append("；config.json 处理失败: ").append(t);
            logWarn("preLaunch 改写 Bingo config.json 失败（已忽略）: " + t);
        }

        // ---- 1b) 关掉 Bingo 的结算纪念地图（26.3 上会抛 HourOfDay 异常，见 MEMENTO_PATTERN） ----
        try {
            if (Files.exists(bingoConfig)) {
                String text = readText(bingoConfig);
                if (text != null) {
                    String patched = replaceBoolean(text, MEMENTO_PATTERN, "false");
                    if (!patched.equals(text)) {
                        writeText(bingoConfig, patched);
                        summary.append("；giveMementoInSurvival -> false（避开 26.3 结算地图异常）");
                    }
                }
            }
        } catch (Throwable t) {
            summary.append("；giveMementoInSurvival 处理失败: ").append(t);
            logWarn("preLaunch 改写 giveMementoInSurvival 失败（已忽略）: " + t);
        }

        // ---- 2) game-options.json 的 itemFilter/itemDistribution 持久化 ----
        //
        // 为什么必须在这里改文件：Bingo 在 server 启动时会用 game-options.json **重新生成初始卡面**
        // （日志 "[CardService] Generating initial cards from game-options.json"），而那一步发生在
        // 我们的 BingoPoolGuard（main entrypoint 的 SERVER_STARTED 监听器）之后，会把守卫刚套用的
        // filter/difficulty 覆盖回文件里的旧值（实测：卡面又只抽 16 个 D 档方块、无特殊目标）。
        // 因此把「想要的 filter + 分布」也在 preLaunch 写进文件，保证初始卡面从第一局起就正确。
        String configuredFilter = readString(gameplayJson, "filter", DEFAULT_FILTER);
        int[] configuredDistribution = readIntArray(gameplayJson, "itemDistribution", DEFAULT_DISTRIBUTION);
        int schema = GameplayConfig.readConfigVersion(gameplayJson);
        if (schema < 9 && (GameplayConfig.LEGACY_RELAY_FILTER.equals(configuredFilter)
                || GameplayConfig.LEGACY_BINGO_FILTER.equals(configuredFilter)
                || GameplayConfig.LEGACY_BINGO_FILTER_V2.equals(configuredFilter))) {
            configuredFilter = DEFAULT_FILTER;
        }
        // Only migrate old defaults once. A user may deliberately select an all-D card.
        if ((schema < 8 && (java.util.Arrays.equals(configuredDistribution, LEGACY_DISTRIBUTION)
                || java.util.Arrays.equals(configuredDistribution, LEGACY_DISTRIBUTION_V2)
                || java.util.Arrays.equals(configuredDistribution, LEGACY_DISTRIBUTION_V3)))
                || (schema < 9 && java.util.Arrays.equals(configuredDistribution, GameplayConfig.LEGACY_ITEM_DISTRIBUTION_V4))) {
            configuredDistribution = DEFAULT_DISTRIBUTION.clone();
        }
        // YAMB reads exactly five integers even when Gameplay stores seven categories.
        configuredDistribution = GameplayConfig.yambDistribution(configuredDistribution);
        if (applyFilter || applyCardDifficulty) {
            Path gameOptions = configDir.resolve(BINGO_DIR).resolve(BINGO_GAME_OPTIONS_FILE);
            if (Files.exists(gameOptions)) {
                try {
                    String text = readText(gameOptions);
                    if (text != null) {
                        String patched = text;
                        boolean changed = false;
                        if (applyCardDifficulty) {
                            String replacement = "\"itemDistribution\": ["
                                    + formatDistribution(configuredDistribution) + "]";
                            String after = ITEM_DISTRIBUTION_PATTERN.matcher(patched)
                                    .replaceAll(Matcher.quoteReplacement(replacement));
                            if (!after.equals(patched)) {
                                patched = after;
                                changed = true;
                                summary.append("；game-options.json itemDistribution -> [")
                                        .append(formatDistribution(configuredDistribution)).append(']');
                            }
                        }
                        if (applyCardGoal) {
                            String goalText = GameplayConfig.normalizeCardGoal(
                                    readString(gameplayJson, "cardGoal", GameplayConfig.DEFAULT_CARD_GOAL));
                            String replacement = "\"goal\": " + GameplayConfig.cardGoalJson(goalText);
                            String after = CARD_GOAL_PATTERN.matcher(patched)
                                    .replaceAll(Matcher.quoteReplacement(replacement));
                            if (!after.equals(patched)) {
                                patched = after;
                                changed = true;
                                summary.append("；game-options.json goal -> ")
                                        .append(goalText);
                            }
                            // 「完成 N 条线就赢」还要求 winCondition = cards:1（打 1 张卡即结束）。
                            String winReplacement = "\"winCondition\": {\"type\": \"cards\", \"cards\": 1}";
                            String afterWin = WIN_CONDITION_PATTERN.matcher(patched)
                                    .replaceAll(Matcher.quoteReplacement(winReplacement));
                            if (!afterWin.equals(patched)) {
                                patched = afterWin;
                                changed = true;
                                summary.append("；game-options.json winCondition -> cards:1");
                            }
                        }
                        if (applyFilter && configuredFilter != null && !configuredFilter.isBlank()) {
                            String replacement = "\"itemFilter\": \""
                                    + configuredFilter.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
                            String after = ITEM_FILTER_PATTERN.matcher(patched)
                                    .replaceAll(Matcher.quoteReplacement(replacement));
                            if (!after.equals(patched)) {
                                patched = after;
                                changed = true;
                                summary.append("；game-options.json itemFilter -> '")
                                        .append(configuredFilter).append('\'');
                            }
                        }
                        if (changed) {
                            writeText(gameOptions, patched);
                        } else {
                            summary.append("；game-options.json filter/分布已是目标值");
                        }
                    }
                } catch (Throwable t) {
                    summary.append("；game-options.json 处理失败: ").append(t);
                    logWarn("preLaunch 改写 game-options.json 失败（已忽略）: " + t);
                }
            } else {
                summary.append("；game-options.json 不存在（Bingo 首次启动会自建，PREGAME 的 filter/difficulty 命令会覆盖）");
            }
        } else {
            summary.append("；applyFilter/applyCardDifficulty 均关闭，跳过 game-options.json");
        }
        return summary.toString();
    }

    /** 从 jar 资源复制 Bingo 默认配置模板；成功返回 true。 */
    private static boolean copyTemplate(Path target) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (InputStream in = GameplayPreLaunch.class.getResourceAsStream(TEMPLATE_RESOURCE)) {
            if (in == null) {
                logWarn("preLaunch 找不到模板资源 " + TEMPLATE_RESOURCE);
                return false;
            }
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        }
    }

    /** 按配置开关把 {@code showQuickStartButton}/{@code hideLobbyPrompt} 改成目标值（保留其余文本）。 */
    static String applySwitches(String text, boolean hideQuickStartButton, boolean hideLobbyPrompt) {
        String out = replaceBoolean(text, QUICK_START_PATTERN,
                hideQuickStartButton ? "false" : "true");
        return replaceBoolean(out, LOBBY_PROMPT_PATTERN, hideLobbyPrompt ? "true" : "false");
    }

    private static String replaceBoolean(String text, Pattern pattern, String desired) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        int last = 0;
        while (matcher.find()) {
            if (desired.equals(matcher.group(2))) {
                continue;
            }
            sb.append(text, last, matcher.start());
            sb.append(matcher.group(1)).append(desired);
            last = matcher.end();
            any = true;
        }
        if (!any) {
            return text;
        }
        sb.append(text, last, text.length());
        return sb.toString();
    }

    static boolean freeBingoSpectators(String gameplayJson) {
        return readSwitch(gameplayJson, "freeBingoSpectators", false);
    }

    /** 从 gameplay 配置文本里读一个布尔开关；缺键/读不到时返回 {@code fallback}。 */
    static boolean readSwitch(String json, String key, boolean fallback) {
        if (json == null) {
            return fallback;
        }
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)")
                .matcher(json);
        if (matcher.find()) {
            return "true".equals(matcher.group(1));
        }
        return fallback;
    }

    /** 从 gameplay 配置文本里读一个字符串值；缺键/读不到时返回 {@code fallback}。 */
    static String readString(String json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(json);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return fallback;
    }

    /** 从 gameplay 配置文本里读 {@code itemDistribution} 数组（如 {@code [0, 0, 0, 0, 25]}）。 */
    static int[] readIntArray(String json, String key, int[] fallback) {
        if (json == null) {
            return fallback;
        }
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[([^\\]]*)\\]")
                .matcher(json);
        if (!matcher.find()) {
            return fallback;
        }
        String body = matcher.group(1).trim();
        if (body.isEmpty()) {
            return fallback;
        }
        String[] parts = body.split(",");
        int[] values = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                values[i] = Integer.parseInt(parts[i].trim());
            }
            return values;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** {@code [0, 0, 0, 0, 25]} -> {@code "0, 0, 0, 0, 25"}（保留 Bingo 文件里的空格风格）。 */
    static String formatDistribution(int[] distribution) {
        if (distribution == null || distribution.length == 0) {
            return "0, 0, 0, 0, 25";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < distribution.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(distribution[i]);
        }
        return sb.toString();
    }

    /**
     * relay-survival 配置补丁：把 {@code config/relay-survival.json} 的
     * {@code bingoLeashSpectators} 设为 {@code false}。
     *
     * <p>为什么在 preLaunch 做：relay 的 {@code RelayConfig.load()} 第一次调用发生在它的 main
     * entrypoint / 命令注册之后，preLaunch 一定更早；relay 读完后会自己 save 回完整配置。
     *
     * <p>文件不存在时写一个最小 JSON（只含该键），Gson 会给其它字段补默认值并保存完整配置。
     */
    private static String patchRelayBingoSpectators(Path configDir, FabricLoader loader,
            boolean freeSpectators) {
        if (!loader.isModLoaded(RELAY_MOD_ID)) {
            return "relay：未安装，跳过旁观牵引设置";
        }
        if (!freeSpectators) {
            return "relay：保留现有 bingoLeashSpectators 设置";
        }
        Path path = configDir.resolve(RELAY_CONFIG_FILE);
        try {
            String text = readText(path);
            if (text == null) {
                if (!Files.notExists(path)) {
                    return "relay：无法读取现有配置，跳过旁观牵引设置";
                }
                writeText(path, "{\n  \"version\": 0,\n  \"" + BINGO_LEASH_SPECTATORS_KEY
                        + "\": false\n}\n");
                return "relay：relay-survival.json 不存在，已创建并写入 "
                        + BINGO_LEASH_SPECTATORS_KEY + "=false";
            }
            String updated = applyRelaySpectatorLeash(text);
            if (updated == null) {
                return "relay：relay-survival.json 解析不出 JSON 对象，跳过";
            }
            if (updated.equals(text)) {
                return "relay：bingoLeashSpectators 已是 false";
            }
            writeText(path, updated);
            return "relay：已写入 bingoLeashSpectators=false（旁观者不再被拴回本队接力者）";
        } catch (Throwable t) {
            logWarn("写 relay-survival.json 失败（旁观牵引保持 relay 默认）: " + t);
            return "relay：写 relay-survival.json 失败: " + t;
        }
    }

    /**
     * 纯函数（可单测）：把 relay 配置 JSON 文本里的 {@code bingoLeashSpectators} 置为 {@code false}。
     *
     * @return 改写后的文本；{@code null} 表示文本不是 JSON 对象（调用方应跳过）；与入参相同表示无需改动
     */
    static String applyRelaySpectatorLeash(String text) {
        if (text == null) {
            return null;
        }
        // Java 的 Matcher 替换语法用 $1 引用分组（\1 不是反向引用，会原样写进文本——
        // 0.9.7 第一版就踩了这个坑：写进去的是非法 JSON，relay 解析失败后回落到默认 true）。
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\"" + BINGO_LEASH_SPECTATORS_KEY + "\"\\s*:\\s*)(true|false)")
                .matcher(text);
        if (matcher.find()) {
            if ("false".equalsIgnoreCase(matcher.group(2))) {
                return text;
            }
            return matcher.replaceFirst("$1false");
        }
        // 没有该键：在结尾的 } 前插入
        int brace = text.lastIndexOf('}');
        if (brace < 0) {
            return null;
        }
        String head = text.substring(0, brace).stripTrailing();
        String sep = head.endsWith("{") ? "\n  " : ",\n  ";
        return head + sep + "\"" + BINGO_LEASH_SPECTATORS_KEY + "\": false\n}\n";
    }

    /**
     * 主模组配置补丁：把 {@code config/infinity.properties} 的 {@code bedAndAnchorRespawn} 设为 true，
     * 并同时设置系统属性（主模组 {@code BooleanSwitch} 优先读系统属性，且只读一次并缓存）。
     *
     * <p>为什么在 preLaunch 做：preLaunch 入口在所有模组的 main entrypoint 之前执行，
     * 而主模组的 {@code bedAndAnchorRespawn()} 第一次读取发生在创建随机维度类型时（服务器启动后），
     * 因此这里写入一定早于读取。
     */
    private static String patchInfinityBedRespawn(Path configDir, FabricLoader loader,
            boolean enable) {
        if (!loader.isModLoaded(INFINITY_MOD_ID)) {
            return "主模组：未安装，跳过床/重生锚与 M39 默认项";
        }
        Path properties = configDir.resolve(INFINITY_CONFIG_FILE);
        String text = readText(properties);
        Map<String, String> plan = planDefaults(text);
        try {
            if (enable) {
                System.setProperty(BED_AND_ANCHOR_RESPAWN_PROPERTY, "true");
            }
            System.setProperty(MAIN_MOD_LOOT_CHEST_SWAP_PROPERTY, "true");
            System.setProperty(MAIN_MOD_LOOT_SINGLE_ITEM_PROPERTY, "true");
            System.setProperty(MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_PROPERTY,
                    MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_VALUE);
            System.setProperty(MAIN_MOD_BIOME_SIZE_MIN_PROPERTY, MAIN_MOD_BIOME_SIZE_MIN_VALUE);
            System.setProperty(MAIN_MOD_BIOME_SIZE_MAX_PROPERTY, MAIN_MOD_BIOME_SIZE_MAX_VALUE);
            // Do not shadow a configured weight with a JVM default on each boot.
            plan.forEach((key, value) -> {
                if (System.getProperty("infinity." + key) == null && !isKeyValue(text, key, value)) {
                    System.setProperty("infinity." + key, value);
                }
            });
        } catch (Throwable t) {
            logWarn("设置主模组系统属性失败（继续写文件）: " + t);
        }
        try {
            if (text == null && !Files.notExists(properties)) {
                return "无法读取 infinity.properties，已保留原文件";
            }
            boolean updated = !isMainModDefaultsSet(text, enable);
            if (updated) {
                String source = text == null ? "# generated by infinity-gameplay\n" : text;
                writeText(properties, applyMainModDefaults(source, enable));
            }
            return "主模组 infinity.properties " + (updated ? "已补齐" : "已读取")
                    + "，群系尺寸 " + MAIN_MOD_BIOME_SIZE_MIN_VALUE + "–" + MAIN_MOD_BIOME_SIZE_MAX_VALUE
                    + "，样板配置 " + plan;
        } catch (Throwable t) {
            logWarn("写 infinity.properties 失败（系统属性已设置，仍会生效）: " + t);
            return "主模组：写 infinity.properties 失败（系统属性已设置）: " + t;
        }
    }

    /**
     * 该 properties 文本里主模组 M39 默认项是否都已是目标值（{@code enableBedAndAnchor} 时也检查床）。
     */
    static boolean isMainModDefaultsSet(String text, boolean enableBedAndAnchor) {
        if (text == null) {
            return false;
        }
        if (OLD_PLAN_NOTE.matcher(text).find()) return false;
        if (enableBedAndAnchor && !isBedAndAnchorRespawnTrue(text)) {
            return false;
        }
        if (!isKeyValue(text, MAIN_MOD_LOOT_CHEST_SWAP_KEY, "true")
                || !isKeyValue(text, MAIN_MOD_BIOME_SIZE_MIN_KEY, MAIN_MOD_BIOME_SIZE_MIN_VALUE)
                || !isKeyValue(text, MAIN_MOD_BIOME_SIZE_MAX_KEY, MAIN_MOD_BIOME_SIZE_MAX_VALUE)) {
            return false;
        }
        // M40: 单物品奖励箱开关与群系份额（主模组默认关闭/500，gameplay 默认开启）。
        if (!isKeyValue(text, MAIN_MOD_LOOT_SINGLE_ITEM_KEY, "true")
                || !isKeyValue(text, MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_KEY,
                        MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_VALUE)) {
            return false;
        }
        for (var entry : planDefaults(text).entrySet()) {
            if (!isKeyValue(text, entry.getKey(), entry.getValue())) return false;
        }
        return isPackedPoolUpgradedOrCustom(text);
    }

    /**
     * Migrate legacy ratios once. In weighted mode valid edits, including zero, must
     * survive both the file patch and JVM priority on the next launch. The two new
     * samples have no legacy ratio, so explicit opt-ins are valid during migration too.
     */
    static Map<String, String> planDefaults(String text) {
        String source = text == null ? "" : text;
        boolean weighted = isKeyValue(source, "plan.mode", "weighted");
        Map<String, String> plan = new LinkedHashMap<>();
        for (String pair : MAIN_MOD_PLAN_DEFAULTS) {
            int split = pair.indexOf('=');
            String key = pair.substring(0, split);
            String value = pair.substring(split + 1);
            if (!key.equals("plan.mode") && (weighted || key.equals("plan.weight.inverted")
                    || key.equals("plan.weight.megastructure"))) {
                String previous = rawPropertyValue(source, key);
                if (previous != null) {
                    try {
                        int weight = Integer.parseInt(previous);
                        if (weight >= 0 && weight <= 1000) value = previous;
                    } catch (NumberFormatException ignored) {
                        // Keep the per-template default for malformed input.
                    }
                }
            }
            plan.put(key, value);
        }
        return plan;
    }

    /** properties 文本里 {@code key} 的值是否等于 {@code expected}（大小写不敏感）。 */
    private static boolean isKeyValue(String text, String key, String expected) {
        if (text == null) return false;
        String actual = rawPropertyValue(text, key);
        return actual != null && expected.equalsIgnoreCase(actual);
    }

    /** properties 文本里 {@code key} 的原始值；没有该键返回 {@code null}。 */
    private static String rawPropertyValue(String text, String key) {
        Matcher matcher = propertyLine(text, key);
        String value = null;
        // java.util.Properties keeps the last definition. A blank value must not
        // consume the next key, even in a CRLF file.
        while (matcher.find()) value = matcher.group(1);
        return value;
    }

    private static Matcher propertyLine(String text, String key) {
        return Pattern.compile("(?m)^\\h*" + Pattern.quote(key)
                + "(?:\\h*[=:]\\h*|\\h+)(.*?)\\h*$").matcher(text);
    }

    /** 读取可能包含空格的整行属性值；没有该键返回 {@code null}。 */
    private static String rawLinePropertyValue(String text, String key) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?m)^\\s*" + java.util.regex.Pattern.quote(key) + "\\s*=\\s*(.*?)\\s*$")
                .matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 归一化逗号分隔结构池：去掉空白项和元素两侧空格。 */
    private static String normalizePoolCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String part : raw.split(",")) {
            String trimmed = part.strip();
            if (!trimmed.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(trimmed);
            }
        }
        return sb.toString();
    }

    /** {@code packed.structurePool} 已是新默认或用户自定义池时返回 true；缺失/空白/旧 3 项返回 false。 */
    static boolean isPackedPoolUpgradedOrCustom(String text) {
        if (text == null) {
            return false;
        }
        String normalized = normalizePoolCsv(rawLinePropertyValue(text, MAIN_MOD_PACKED_POOL_KEY));
        return !normalized.isEmpty() && !MAIN_MOD_PACKED_POOL_LEGACY.equalsIgnoreCase(normalized);
    }

    /** 仅当 {@code packed.structurePool} 缺失、为空或仍是旧版 3 项默认时升级；用户自定义值原样保留。 */
    static String upgradePackedPoolProperty(String text) {
        String base = text == null ? "" : text;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?m)^\\s*" + java.util.regex.Pattern.quote(MAIN_MOD_PACKED_POOL_KEY)
                        + "\\s*=\\s*(.*?)\\s*$")
                .matcher(base);
        if (matcher.find()) {
            String normalized = normalizePoolCsv(matcher.group(1));
            if (normalized.isEmpty() || MAIN_MOD_PACKED_POOL_LEGACY.equalsIgnoreCase(normalized)) {
                return matcher.replaceFirst(Matcher.quoteReplacement(
                        MAIN_MOD_PACKED_POOL_KEY + "=" + MAIN_MOD_PACKED_POOL_VALUE));
            }
            return base;
        }
        String suffix = base.endsWith("\n") || base.isEmpty() ? "" : "\n";
        return base + suffix
                + "\n# packed.structurePool: 堆叠样板结构候选池（gameplay 自动把旧 3 项默认升级为 9 项，自定义值保留）\n"
                + MAIN_MOD_PACKED_POOL_KEY + "=" + MAIN_MOD_PACKED_POOL_VALUE + "\n";
    }

    /**
     * 纯文本补丁（可单测）：保证主模组 M39 默认项——战利品箱调换开启、群系尺寸更小；
     * {@code enableBedAndAnchor} 时同时保留旧的床/重生锚补丁。已有的其它键原样保留。
     *
     * @param text               原 properties 文本（null 视为空文件）
     * @param enableBedAndAnchor 是否同时把 {@code bedAndAnchorRespawn} 设为 true
     * @return 补丁后的文本
     */
    static String applyMainModDefaults(String text, boolean enableBedAndAnchor) {
        String patched = text == null ? "" : text;
        if (!patched.contains("# " + PLAN_NOTE) && rawPropertyValue(patched, "plan.mode") != null) {
            patched = OLD_PLAN_NOTE.matcher(patched).replaceFirst("# " + PLAN_NOTE + "$1");
        }
        patched = OLD_PLAN_NOTE.matcher(patched).replaceAll("");
        if (enableBedAndAnchor) {
            patched = applyBedAndAnchorProperty(patched);
        }
        patched = upsertProperty(patched, MAIN_MOD_LOOT_CHEST_SWAP_KEY, "true",
                "loot.chestSwap: true = 随机维度的奖励箱（BonusChestFeature 放置的 spawn_bonus_chest）"
                        + "按群系换成 1-2 种其它表；结构箱一律不换（由 infinity-gameplay 默认开启；"
                        + "主模组默认关闭）");
        patched = upsertProperty(patched, MAIN_MOD_LOOT_SINGLE_ITEM_KEY, "true",
                "loot.singleItem: true = 50% 的群系的奖励箱换成「内含单个随机物品」的箱子，"
                        + "物品从生存可获得全池抽（不抽该维度方块子集）；由 infinity-gameplay 默认开启，"
                        + "主模组默认关闭");
        patched = upsertProperty(patched, MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_KEY,
                MAIN_MOD_LOOT_SINGLE_ITEM_SHARE_VALUE,
                "loot.singleItemBiomeShare: 单物品奖励箱命中的群系份额（千分比），"
                        + "500 = 50%（gameplay 默认；主模组默认也是 500）");
        patched = upsertProperty(patched, MAIN_MOD_BIOME_SIZE_MIN_KEY, MAIN_MOD_BIOME_SIZE_MIN_VALUE,
                "biome.size.min: 随机维度群系的最小尺寸（块）；gameplay 默认 256（主模组默认 1024），"
                        + "数字越小群系越密");
        patched = upsertProperty(patched, MAIN_MOD_BIOME_SIZE_MAX_KEY, MAIN_MOD_BIOME_SIZE_MAX_VALUE,
                "biome.size.max: 随机维度群系的最大尺寸（块）；gameplay 默认 512（主模组默认 1024）");
        for (var entry : planDefaults(text).entrySet()) {
            String comment = entry.getKey().equals("plan.mode")
                    ? PLAN_NOTE : "";
            patched = upsertProperty(patched, entry.getKey(), entry.getValue(), comment);
        }
        patched = upgradePackedPoolProperty(patched);
        return patched;
    }

    /** 把 {@code key=value} 改成目标值；没有该键则追加（带一行注释）。 */
    private static String upsertProperty(String text, String key, String value, String comment) {
        Matcher matcher = propertyLine(text, key);
        int start = -1;
        int end = -1;
        while (matcher.find()) {
            start = matcher.start(1);
            end = matcher.end(1);
        }
        if (start >= 0) {
            if (value.equalsIgnoreCase(text.substring(start, end))) return text;
            return text.substring(0, start) + value + text.substring(end);
        }
        String suffix = text.endsWith("\n") || text.isEmpty() ? "" : "\n";
        String note = comment.isEmpty() ? "" : "\n# " + comment + "\n";
        return text + suffix + note + key + "=" + value + "\n";
    }

    /** 该 properties 文本里 {@code bedAndAnchorRespawn} 是否已经是 true。 */
    static boolean isBedAndAnchorRespawnTrue(String text) {
        if (text == null) {
            return false;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?m)^\\s*" + BED_AND_ANCHOR_RESPAWN_KEY + "\\s*=\\s*(\\S+)\\s*$")
                .matcher(text);
        return matcher.find() && "true".equalsIgnoreCase(matcher.group(1));
    }

    /**
     * 纯文本补丁（可单测）：把 {@code bedAndAnchorRespawn} 改成 true；没有该键则追加。
     *
     * @param text 原 properties 文本（不能为 null）
     * @return 补丁后的文本（已为 true 时原样返回）
     */
    static String applyBedAndAnchorProperty(String text) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?m)^\\s*" + BED_AND_ANCHOR_RESPAWN_KEY + "\\s*=\\s*(\\S+)\\s*$")
                .matcher(text);
        if (matcher.find()) {
            if ("true".equalsIgnoreCase(matcher.group(1))) {
                return text;
            }
            return matcher.replaceFirst(BED_AND_ANCHOR_RESPAWN_KEY + "=true");
        }
        String suffix = text.endsWith("\n") || text.isEmpty() ? "" : "\n";
        return text + suffix
                + "\n# bedAndAnchorRespawn: true = 随机维度里床/重生锚可以设置重生点（由 infinity-gameplay 开启）\n"
                + BED_AND_ANCHOR_RESPAWN_KEY + "=true\n";
    }

    private static String readText(Path path) {
        try {
            if (!Files.exists(path)) {
                return null;
            }
            String text = Files.readString(path, StandardCharsets.UTF_8);
            // 去掉 UTF-8 BOM：Bingo 用 kotlinx-serialization 严格解析，开头有 BOM 会直接抛
            // "Expected start of the object '{', but had '\uFEFF'"，然后整份 game-options 回默认值
            // （实测：itemDistribution 被写回 [0,0,0,9,16]，加权分布失效）。
            if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }
            return text;
        } catch (Throwable t) {
            logWarn("preLaunch 读取失败 " + path + ": " + t);
            return null;
        }
    }

    private static void writeText(Path path, String text) throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void logInfo(String message) {
        try {
            LoggerFactory.getLogger("gameplay").info("[gameplay/preLaunch] {}", message);
        } catch (Throwable t) {
            System.out.println("[gameplay/preLaunch] " + message);
        }
    }

    private static void logWarn(String message) {
        try {
            LoggerFactory.getLogger("gameplay").warn("[gameplay/preLaunch] {}", message);
        } catch (Throwable t) {
            System.out.println("[gameplay/preLaunch] WARN " + message);
        }
    }
}
