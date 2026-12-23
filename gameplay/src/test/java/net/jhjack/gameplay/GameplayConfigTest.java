package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/** {@link GameplayConfig} 的纯逻辑单测（不加载 Minecraft/Bingo 类，可在普通 JVM 里跑）。 */
class GameplayConfigTest {

    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("gameplay-test");

    @Test
    void defaultsAreSafe() {
        GameplayConfig config = new GameplayConfig();
        assertEquals(10, config.configVersion, "默认配置结构版本（0.9.48）");
        assertTrue(config.relay.enabled, "接力换维默认开启");
        assertTrue(config.relay.bingoOnly, "默认只接管 Bingo 模式");
        assertTrue(config.relay.hopOnStart, "首个接力者默认立刻换维");
        assertTrue(config.relay.moveSpectators, "默认换维时带走同队旁观者（0.9.8 回退）");
        assertFalse(config.relay.freeBingoSpectators, "默认保留 relay 的 Bingo 旁观牵引（最近的生存玩家，不分队伍）");
        assertTrue(config.relay.keepInAssignedDimension, "默认把接力者留在分配维度");
        assertTrue(config.relay.soloTurnTimer, "默认接管单人队计时");
        assertEquals(600, config.relay.soloTurnSeconds, "单人队默认 10 分钟换一次维度");
        assertEquals(10, config.relay.hopDelayTicks, "交接后默认延迟 10 tick 换维");
        assertTrue(config.bingo.applyFilter, "默认开启 Bingo 卡池守卫");
        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, config.bingo.filter);
        assertEquals("+infinity_all_items +infinity_relay_goals -unobtainable",
                GameplayConfig.DEFAULT_BINGO_FILTER, "0.5.0 卡池 = 全部物品 + 自定义目标");
        assertTrue(config.bingo.applyCardDifficulty, "默认每局 PREGAME 套用卡面难度分布");
        assertTrue(config.bingo.randomizeItemCount, "默认把 item 格子数量随机化");
        assertTrue(config.bingo.randomizeCompositeGoals, "默认随机化“真正随机”的复合目标");
        assertEquals(0.15, config.bingo.randomGoalEscapeProbability, 1e-9,
                "默认 15% 概率跳过家族、直接全池随机");
        assertEquals(2, config.bingo.compositeGoalMinKinds);
        assertEquals(6, config.bingo.compositeGoalMaxKinds);
        assertEquals(1, config.bingo.itemCountMin);
        assertEquals(64, config.bingo.itemCountMax);
        assertTrue(config.bingo.randomizeCompositeGoals, "默认把复合目标的种类集合随机化");
        assertEquals(2, config.bingo.compositeGoalMinKinds, "默认最少抽 2 种");
        assertEquals(6, config.bingo.compositeGoalMaxKinds, "默认最多抽 6 种");
        assertTrue(config.deathProtection.enabled, "默认启用非生物伤害免死");
        assertEquals(1.0, config.deathProtection.healthFloor, 1e-9, "默认保底线 = 半颗心");
        assertTrue(config.deathProtection.extinguishFire, "默认火焰伤害触发保底时熄火一次");
        assertTrue(config.voidRescue.enabled, "默认启用虚空救援");
        assertTrue(config.bingo.hideLobbyPrompt, "默认进服隐藏 Bingo 大厅提示");
        assertTrue(config.bingo.hideQuickStartButton, "默认隐藏客户端标题界面 BINGO! 按钮");
        assertArrayEquals(new int[] {1, 5, 0, 1, 1, 2, 15}, config.bingo.itemDistribution,
                "默认卡面分布 = S(铜系列)1 + A(随机池)5 + B(其它固定复合)0 + C(进度)4 + D(物品)15");
        assertEquals(100, config.bingo.checkIntervalTicks);
    }

    @Test
    void sanitizeClampsOutOfRangeValues() {
        GameplayConfig config = new GameplayConfig();
        config.relay.soloTurnSeconds = 1;
        config.relay.avoidRecentPerTeam = 99;
        config.relay.hopDelayTicks = 0;
        config.bingo.checkIntervalTicks = 1;

        config.sanitize(LOG);

        assertEquals(10, config.relay.soloTurnSeconds);
        assertEquals(20, config.relay.avoidRecentPerTeam);
        assertEquals(1, config.relay.hopDelayTicks);
        assertEquals(20, config.bingo.checkIntervalTicks);
    }

    @Test
    void sanitizeClampsItemCountRange() {
        GameplayConfig low = new GameplayConfig();
        low.bingo.itemCountMin = 0;
        low.bingo.itemCountMax = 0;
        low.sanitize(LOG);
        assertEquals(1, low.bingo.itemCountMin, "下限至少 1");
        assertEquals(1, low.bingo.itemCountMax, "上限不得小于下限");

        GameplayConfig high = new GameplayConfig();
        high.bingo.itemCountMin = 8;
        high.bingo.itemCountMax = 999;
        high.sanitize(LOG);
        assertEquals(8, high.bingo.itemCountMin);
        assertEquals(64, high.bingo.itemCountMax, "上限不超过 64");
    }

    @Test
    void sanitizeClampsCompositeKindRange() {
        // min ≥1、max ≥min、两者都 ≤12。
        GameplayConfig low = new GameplayConfig();
        low.bingo.compositeGoalMinKinds = 0;
        low.bingo.compositeGoalMaxKinds = 0;
        low.sanitize(LOG);
        assertEquals(1, low.bingo.compositeGoalMinKinds, "下限至少 1 种");
        assertEquals(1, low.bingo.compositeGoalMaxKinds, "上限不得小于下限");

        GameplayConfig inverted = new GameplayConfig();
        inverted.bingo.compositeGoalMinKinds = 8;
        inverted.bingo.compositeGoalMaxKinds = 2;
        inverted.sanitize(LOG);
        assertEquals(8, inverted.bingo.compositeGoalMinKinds);
        assertEquals(8, inverted.bingo.compositeGoalMaxKinds, "max < min 时抬到 min");

        GameplayConfig huge = new GameplayConfig();
        huge.bingo.compositeGoalMinKinds = 20;
        huge.bingo.compositeGoalMaxKinds = 99;
        huge.sanitize(LOG);
        assertEquals(12, huge.bingo.compositeGoalMinKinds, "min 不超过 12");
        assertEquals(12, huge.bingo.compositeGoalMaxKinds, "max 不超过 12");

        GameplayConfig normal = new GameplayConfig();
        normal.bingo.compositeGoalMinKinds = 2;
        normal.bingo.compositeGoalMaxKinds = 99;
        normal.sanitize(LOG);
        assertEquals(2, normal.bingo.compositeGoalMinKinds, "合法区间保持不变");
        assertEquals(12, normal.bingo.compositeGoalMaxKinds);
    }

    @Test
    void sanitizeKindRangeIsPure() {
        assertArrayEquals(new int[] {1, 1}, GameplayConfig.sanitizeKindRange(0, 0));
        assertArrayEquals(new int[] {8, 8}, GameplayConfig.sanitizeKindRange(8, 2));
        assertArrayEquals(new int[] {12, 12}, GameplayConfig.sanitizeKindRange(20, 99));
        assertArrayEquals(new int[] {2, 12}, GameplayConfig.sanitizeKindRange(2, 99));
        assertArrayEquals(new int[] {3, 5}, GameplayConfig.sanitizeKindRange(3, 5));
        assertArrayEquals(new int[] {1, 6}, GameplayConfig.sanitizeKindRange(-4, 6));
    }

    @Test
    void cardGoalDefaultsToOneLine() {
        assertEquals("lines:1", GameplayConfig.DEFAULT_CARD_GOAL, "默认 = 完成 1 条连线算赢");
        GameplayConfig config = new GameplayConfig();
        assertEquals("lines:1", config.bingo.cardGoal);
        assertTrue(config.bingo.applyCardGoal);
        assertTrue(GameplayConfig.isValidCardGoal(config.bingo.cardGoal));
    }

    @Test
    void winConditionDefaultsToOneCard() {
        GameplayConfig config = new GameplayConfig();
        assertEquals(1, config.bingo.winConditionCards, "默认打完 1 张卡即结束整局");
        assertTrue(config.bingo.applyWinCondition);
    }

    @Test
    void sanitizeClampsWinConditionCards() {
        GameplayConfig low = new GameplayConfig();
        low.bingo.winConditionCards = -3;
        low.sanitize(LOG);
        assertEquals(0, low.bingo.winConditionCards);

        GameplayConfig high = new GameplayConfig();
        high.bingo.winConditionCards = 200;
        high.sanitize(LOG);
        assertEquals(99, high.bingo.winConditionCards);
    }

    @Test
    void cardGoalValidation() {
        assertTrue(GameplayConfig.isValidCardGoal("lines:1"));
        assertTrue(GameplayConfig.isValidCardGoal("lines:11"));
        assertTrue(GameplayConfig.isValidCardGoal("items:25"));
        assertTrue(GameplayConfig.isValidCardGoal("full_card"));
        assertTrue(GameplayConfig.isValidCardGoal(" LINES:3 "));
        assertFalse(GameplayConfig.isValidCardGoal("lines:0"));
        assertFalse(GameplayConfig.isValidCardGoal("lines:12"));
        assertFalse(GameplayConfig.isValidCardGoal("items:26"));
        assertFalse(GameplayConfig.isValidCardGoal("cards:1"));
        assertFalse(GameplayConfig.isValidCardGoal("lines"));
        assertFalse(GameplayConfig.isValidCardGoal(null));
    }

    @Test
    void cardGoalJsonMatchesBingoShape() {
        assertEquals("{\"type\": \"lines\", \"lines\": 1}", GameplayConfig.cardGoalJson("lines:1"));
        assertEquals("{\"type\": \"items\", \"items\": 25}", GameplayConfig.cardGoalJson("full_card"));
        assertEquals("{\"type\": \"items\", \"items\": 5}", GameplayConfig.cardGoalJson(" ITEMS:5 "));
    }

    @Test
    void sanitizeFallsBackOnInvalidCardGoal() {
        GameplayConfig config = new GameplayConfig();
        config.bingo.cardGoal = "nonsense";
        config.sanitize(LOG);
        assertEquals("lines:1", config.bingo.cardGoal);
    }

    @Test
    void sanitizeClampsDeathProtectionFloor() {
        GameplayConfig config = new GameplayConfig();
        config.deathProtection.healthFloor = -1;
        config.sanitize(LOG);
        assertEquals(0.5, config.deathProtection.healthFloor);

        GameplayConfig high = new GameplayConfig();
        high.deathProtection.healthFloor = 99;
        high.sanitize(LOG);
        assertEquals(20.0, high.deathProtection.healthFloor);
    }

    @Test
    void sanitizeClampsRandomGoalEscapeProbabilityAndKinds() {
        GameplayConfig config = new GameplayConfig();
        config.bingo.randomGoalEscapeProbability = -1;
        config.bingo.compositeGoalMinKinds = 0;
        config.bingo.compositeGoalMaxKinds = 99;
        config.sanitize(LOG);
        assertEquals(0.0, config.bingo.randomGoalEscapeProbability);
        assertEquals(1, config.bingo.compositeGoalMinKinds);
        assertEquals(12, config.bingo.compositeGoalMaxKinds);

        GameplayConfig high = new GameplayConfig();
        high.bingo.randomGoalEscapeProbability = 5;
        high.sanitize(LOG);
        assertEquals(1.0, high.bingo.randomGoalEscapeProbability);
    }

    @Test
    void sanitizeClampsItemDistributionPerTierAndSum() {
        GameplayConfig config = new GameplayConfig();
        config.bingo.itemDistribution = new int[] {-5, 0, 0, 0, 30};
        config.sanitize(LOG);
        assertArrayEquals(new int[] {0, 0, 0, 0, 0, 0, 25}, config.bingo.itemDistribution,
                "每项夹到 0..25，总和 ≤25");

        GameplayConfig config2 = new GameplayConfig();
        config2.bingo.itemDistribution = new int[] {10, 10, 10, 10, 10};
        config2.sanitize(LOG);
        assertArrayEquals(new int[] {10, 10, 5, 0, 0, 0, 0}, config2.bingo.itemDistribution,
                "总和超过 25 时从前往后削减");
    }

    @Test
    void sanitizeResetsBadItemDistributionArray() {
        GameplayConfig wrongLength = new GameplayConfig();
        wrongLength.bingo.itemDistribution = new int[] {1, 2, 3};
        wrongLength.sanitize(LOG);
        assertArrayEquals(new int[] {1, 5, 0, 1, 1, 2, 15}, wrongLength.bingo.itemDistribution,
                "长度不是 5 → 回默认");

        GameplayConfig nullArray = new GameplayConfig();
        nullArray.bingo.itemDistribution = null;
        nullArray.sanitize(LOG);
        assertArrayEquals(new int[] {1, 5, 0, 1, 1, 2, 15}, nullArray.bingo.itemDistribution,
                "null → 回默认");
    }

    @Test
    void sanitizeFillsMissingSections() {
        GameplayConfig config = new GameplayConfig();
        config.bingo = null;
        config.relay = null;

        config.sanitize(LOG);

        assertNotNull(config.bingo, "bingo 段缺失时补默认值");
        assertNotNull(config.relay, "relay 段缺失时补默认值");
        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, config.bingo.filter);
        assertArrayEquals(new int[] {1, 5, 0, 1, 1, 2, 15}, config.bingo.itemDistribution);
    }

    @Test
    void emptyFilterIsKeptAsEmpty() {
        // 空字符串 filter 是合法值（= 不执行 /bingo filter），不能被回退成默认值。
        GameplayConfig config = new GameplayConfig();
        config.bingo.filter = "";
        config.sanitize(LOG);
        assertEquals("", config.bingo.filter);
    }

    @Test
    void nullFilterFallsBackToDefault() {
        GameplayConfig config = new GameplayConfig();
        config.bingo.filter = null;

        config.sanitize(LOG);

        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, config.bingo.filter);
    }

    @Test
    void oldConfigWithoutVersionMigratesToV3AndNewFilter(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "bingo": { "filter": "+infinity_all_blocks -unobtainable" },
                  "relay": { "enabled": false, "hopOnStart": true }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion, "旧配置应升级到 0.9.48 结构版本");
        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, config.bingo.filter,
                "旧默认 filter 应换成 0.5.0 新默认（含 infinity_all_items）");
        assertTrue(config.relay.enabled, "0.3.x 默认接管 relay（旧 false 被迁移为 true）");
        String saved = Files.readString(file);
        assertTrue(saved.contains("\"configVersion\": 10"), "迁移后写回 configVersion=10");
        assertTrue(saved.contains("infinity_all_items"), "迁移后文件里是新 filter");
    }

    @Test
    void v1ConfigMigratesVersionButKeepsCustomFilter(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 1,
                  "bingo": {
                    "filter": "+infinity_all_blocks -unobtainable -minecraft:spawner",
                    "applyFilter": true,
                    "checkIntervalTicks": 100
                  },
                  "relay": { "enabled": false }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion, "v1 → v10");
        assertEquals("+infinity_all_blocks -unobtainable -minecraft:spawner", config.bingo.filter,
                "用户自定义 filter 必须保留，不能被默认值覆盖");
        assertTrue(config.relay.enabled, "v1 的 relay.enabled=false 仍迁移为 true");
    }

    @Test
    void v2ConfigMigratesFilterButKeepsRelayFlag(@TempDir Path tempDir) throws Exception {
        // 0.4.0 生成的配置：configVersion=2 + 旧默认（只有方块）的 filter → 应换成 0.5.0 默认，
        // 但 relay.enabled 已经是 0.4.0 的语义（默认 true），显式 false 不再被迁移。
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 2,
                  "bingo": {
                    "filter": "+infinity_all_blocks +infinity_extra_goals -unobtainable",
                    "hideLobbyPrompt": false
                  },
                  "relay": { "enabled": false }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion, "v2 → v10");
        assertEquals(GameplayConfig.DEFAULT_BINGO_FILTER, config.bingo.filter,
                "0.4.0 的旧默认 filter（只有方块）换成 0.5.0 默认（全部物品）");
        assertFalse(config.relay.enabled, "v2 显式关闭 relay 不应被迁移");
        assertFalse(config.bingo.hideLobbyPrompt, "用户关掉的大厅提示保留");
    }

    @Test
    void v3ConfigMigratesVersionButKeepsFilter(@TempDir Path tempDir) throws Exception {
        // 0.6.0 生成的配置（configVersion=3）：只升级版本号，filter/开关保持原样。
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 3,
                  "bingo": {
                    "filter": "+infinity_all_items -unobtainable",
                    "randomizeCompositeGoals": false
                  },
                  "relay": { "enabled": true }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion, "v3 → v10");
        assertEquals("+infinity_all_items -unobtainable", config.bingo.filter, "v3 自定义 filter 保留");
        assertFalse(config.bingo.randomizeCompositeGoals, "用户关掉的复合目标随机保留");
    }

    @Test
    void v4ConfigMigratesLegacyDistributionToWeighted(@TempDir Path tempDir) throws Exception {
        // 0.7.0 及更早生成的配置：25 格全从 D 档抽 → 0.8.0 换成 B=8 / C=2 / D=15。
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 4,
                  "bingo": {
                    "itemDistribution": [0, 0, 0, 0, 25],
                    "randomizeCompositeGoals": true
                  },
                  "relay": { "enabled": true }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion, "v4 → v10");
        assertArrayEquals(new int[] {1, 5, 0, 1, 1, 2, 15}, config.bingo.itemDistribution,
                "旧默认分布应迁移为 0.9.1 分布");
        String saved = Files.readString(file);
        assertTrue(saved.contains("15"), "迁移后写回新分布");
    }

    @Test
    void v4ConfigKeepsCustomDistribution(@TempDir Path tempDir) throws Exception {
        // 用户自定义的分布不能被迁移覆盖。
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 4,
                  "bingo": { "itemDistribution": [1, 2, 3, 4, 15] },
                  "relay": { "enabled": true }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertArrayEquals(new int[] {1, 2, 3, 1, 1, 2, 15}, config.bingo.itemDistribution,
                "自定义分布必须保留");
    }

    @Test
    void v8CustomSettingsArePreserved(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("infinity-gameplay.json");
        Files.writeString(file, """
                {
                  "configVersion": 8,
                  "bingo": {
                    "filter": "+items -unobtainable",
                    "itemDistribution": [0, 0, 8, 2, 15],
                    "hideLobbyPrompt": false,
                    "randomizeItemCount": false,
                    "itemCountMin": 2,
                    "itemCountMax": 8
                  },
                  "relay": { "enabled": false }
                }
                """);

        GameplayConfig config = GameplayConfig.load(file, LOG);

        assertEquals(10, config.configVersion);
        assertEquals("+items -unobtainable", config.bingo.filter, "v3 配置原样保留");
        assertFalse(config.relay.enabled, "v3 显式关闭 relay 不应被迁移");
        assertFalse(config.bingo.hideLobbyPrompt);
        assertFalse(config.bingo.randomizeItemCount);
        assertEquals(2, config.bingo.itemCountMin);
        assertEquals(8, config.bingo.itemCountMax);
    }

    @Test
    void describeMentionsCurrentKeys() {
        GameplayConfig config = new GameplayConfig();
        String text = config.describe();
        assertTrue(text.contains("relay.enabled"), text);
        assertTrue(text.contains("bingoOnly"), text);
        assertTrue(text.contains("soloTurnTimer"), text);
        assertTrue(text.contains("bingo.applyFilter"), text);
        assertTrue(text.contains("applyCardDifficulty"), text);
        assertTrue(text.contains("itemDistribution"), text);
        assertTrue(text.contains("randomizeItemCount"), text);
        assertTrue(text.contains("itemCount=1..64"), text);
        assertTrue(text.contains("randomGoalEscape"), text);
        assertTrue(text.contains("deathProtection"), text);
        assertTrue(text.contains("compositeGoalKinds"), text);
        assertTrue(text.contains("randomizeCompositeGoals"), text);
        assertTrue(text.contains("compositeGoalKinds=2..6"), text);
        assertTrue(text.contains("hideLobbyPrompt"), text);
        assertTrue(text.contains("hideQuickStartButton"), text);
        assertFalse(text.contains("bingoSyncTeams"), "0.3.0 已删除 Bingo 队伍同步配置");
    }
}
