package net.jhjack.gameplay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** {@link GameplayPreLaunch} 的纯文本补丁逻辑单测（不加载 Minecraft/Bingo 类）。 */
class GameplayPreLaunchTest {

    @Test
    void firstLaunchDoesNotSilentlyDisableRelaySpectatorLeash() {
        assertEquals(new GameplayConfig().relay.freeBingoSpectators, GameplayPreLaunch.freeBingoSpectators(null));
        assertFalse(GameplayPreLaunch.freeBingoSpectators("{\"relay\": {}}"));
        assertFalse(GameplayPreLaunch.freeBingoSpectators("{\"relay\": {\"freeBingoSpectators\": false}}"));
        assertTrue(GameplayPreLaunch.freeBingoSpectators("{\"relay\": {\"freeBingoSpectators\": true}}"));
    }

    @Test
    void readSwitchUsesConfigValueOrDefault() {
        String json = """
                {
                  "bingo": {
                    "hideQuickStartButton": false,
                    "hideLobbyPrompt": true
                  }
                }
                """;
        assertFalse(GameplayPreLaunch.readSwitch(json, "hideQuickStartButton", true));
        assertTrue(GameplayPreLaunch.readSwitch(json, "hideLobbyPrompt", false));
        // 缺键 = 默认（Bingo 默认值是 showQuickStartButton=true / hideLobbyPrompt=false，
        // 所以不带键的旧配置按「要隐藏」处理，即 fallback=true）。
        assertTrue(GameplayPreLaunch.readSwitch(json, "applyCardDifficulty", true));
        assertFalse(GameplayPreLaunch.readSwitch(null, "hideLobbyPrompt", false));
    }

    @Test
    void applySwitchesFlipsBingoDefaultsAndKeepsAdjacentText() {
        String config = """
                {
                    "client": { "showQuickStartButton": true, "enableHud": true },
                    "server": { "defaultPlayerSettings": { "hideLobbyPrompt": false, "scoreboard": true } }
                }
                """;
        String patched = GameplayPreLaunch.applySwitches(config, true, true);
        assertTrue(patched.contains("\"showQuickStartButton\": false"), patched);
        assertTrue(patched.contains("\"hideLobbyPrompt\": true"), patched);
        assertTrue(patched.contains("\"enableHud\": true"), "其他键必须原样保留");
        assertTrue(patched.contains("\"scoreboard\": true"), "其他键必须原样保留");
    }

    @Test
    void applySwitchesSupportsOptOut() {
        String config = """
                {
                    "client": { "showQuickStartButton": false },
                    "server": { "defaultPlayerSettings": { "hideLobbyPrompt": true } }
                }
                """;
        String patched = GameplayPreLaunch.applySwitches(config, false, false);
        assertTrue(patched.contains("\"showQuickStartButton\": true"), patched);
        assertTrue(patched.contains("\"hideLobbyPrompt\": false"), patched);
    }

    @Test
    void applySwitchesIsNoOpWhenAlreadyTargetState() {
        String config = """
                {
                    "client": { "showQuickStartButton": false },
                    "server": { "defaultPlayerSettings": { "hideLobbyPrompt": true } }
                }
                """;
        String patched = GameplayPreLaunch.applySwitches(config, true, true);
        assertTrue(patched.equals(config), "已是目标状态时不得改动内容（避免无谓写盘）");
    }

    @Test
    void jarTemplateResourceIsValidAndPrefilled() throws Exception {
        try (InputStream in = GameplayPreLaunchTest.class.getResourceAsStream(
                "/infinity/bingo-config-template.json")) {
            assertNotNull(in, "jar 里必须内置 infinity/bingo-config-template.json");
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains("\"version\": 32"), "模板必须是 Bingo 2.15.1 config 格式（version 32）");
            assertTrue(text.contains("\"showQuickStartButton\": false"), "模板默认隐藏 BINGO! 按钮");
            assertTrue(text.contains("\"hideLobbyPrompt\": true"), "模板默认隐藏大厅提示");
            Matcher uuid = Pattern.compile(
                    "\"statsHostId\"\\s*:\\s*\"([0-9a-fA-F-]{36})\"").matcher(text);
            assertTrue(uuid.find(), "模板必须带 statsHostId");
            assertNotNull(java.util.UUID.fromString(uuid.group(1)), "statsHostId 必须是合法 UUID");
        }
    }

    @Test
    void bedAndAnchorPropertyIsAppendedWhenMissing() {
        String out = GameplayPreLaunch.applyBedAndAnchorProperty("arrivalRandomY=true\n");
        org.junit.jupiter.api.Assertions.assertTrue(out.contains("bedAndAnchorRespawn=true"), out);
        org.junit.jupiter.api.Assertions.assertTrue(out.contains("arrivalRandomY=true"), "原有键必须保留");
        org.junit.jupiter.api.Assertions.assertTrue(
                GameplayPreLaunch.isBedAndAnchorRespawnTrue(out));
    }

    @Test
    void bedAndAnchorPropertyIsOverwrittenWhenFalse() {
        String out = GameplayPreLaunch.applyBedAndAnchorProperty(
                "arrivalRandomY=true\nbedAndAnchorRespawn=false\n");
        org.junit.jupiter.api.Assertions.assertTrue(out.contains("bedAndAnchorRespawn=true"), out);
        org.junit.jupiter.api.Assertions.assertFalse(out.contains("bedAndAnchorRespawn=false"), out);
    }

    @Test
    void bedAndAnchorPropertyIsLeftAloneWhenAlreadyTrue() {
        String text = "bedAndAnchorRespawn=true\n";
        org.junit.jupiter.api.Assertions.assertEquals(text,
                GameplayPreLaunch.applyBedAndAnchorProperty(text));
        org.junit.jupiter.api.Assertions.assertTrue(GameplayPreLaunch.isBedAndAnchorRespawnTrue(text));
    }

    @Test
    void bedAndAnchorSwitchDefaultsToEnabled() {
        org.junit.jupiter.api.Assertions.assertTrue(
                GameplayPreLaunch.readSwitch(null, "enableBedAndAnchorRespawn", true));
        org.junit.jupiter.api.Assertions.assertTrue(
                GameplayPreLaunch.readSwitch("{}", "enableBedAndAnchorRespawn", true));
        org.junit.jupiter.api.Assertions.assertFalse(
                GameplayPreLaunch.readSwitch("{\"enableBedAndAnchorRespawn\": false}",
                        "enableBedAndAnchorRespawn", true));
    }

    /** relay 配置补丁：把 bingoLeashSpectators 从 true 改成 false，且必须写出合法 JSON。 */
    @Test
    void relaySpectatorLeashPatchRewritesTrueToFalse() {
        String json = "{\n  \"bingoLeashSpectators\": true,\n  \"baseTurnSeconds\": 600\n}\n";
        String out = GameplayPreLaunch.applyRelaySpectatorLeash(json);
        assertNotNull(out);
        assertFalse(out.contains(": true,"), "true 必须改掉: " + out);
        assertTrue(out.contains("\"bingoLeashSpectators\": false"), out);
        assertTrue(out.contains("\"baseTurnSeconds\": 600"), "其它键必须保留: " + out);
        // 改写后的文本必须仍是合法 JSON（0.9.7 第一版用 \1 写坏了文件，relay 回落到默认 true）
        com.google.gson.JsonObject parsed = com.google.gson.JsonParser.parseString(out).getAsJsonObject();
        assertFalse(parsed.get("bingoLeashSpectators").getAsBoolean());
    }

    @Test
    void relaySpectatorLeashPatchAppendsMissingKey() {
        String out = GameplayPreLaunch.applyRelaySpectatorLeash("{\n  \"baseTurnSeconds\": 600\n}\n");
        assertNotNull(out);
        com.google.gson.JsonObject parsed = com.google.gson.JsonParser.parseString(out).getAsJsonObject();
        assertFalse(parsed.get("bingoLeashSpectators").getAsBoolean());
        assertEquals(600, parsed.get("baseTurnSeconds").getAsInt());
    }

    @Test
    void relaySpectatorLeashPatchIsIdempotent() {
        String already = "{\n  \"bingoLeashSpectators\": false\n}\n";
        assertEquals(already, GameplayPreLaunch.applyRelaySpectatorLeash(already));
    }

    @Test
    void relaySpectatorLeashPatchSkipsNonJson() {
        assertNull(GameplayPreLaunch.applyRelaySpectatorLeash("not a json object"));
        assertNull(GameplayPreLaunch.applyRelaySpectatorLeash(null));
    }

    @Test
    void cardGoalJsonIsValidBingoSyntax() {
        assertEquals("{\"type\": \"lines\", \"lines\": 1}", GameplayConfig.cardGoalJson("lines:1"));
        assertTrue(GameplayConfig.cardGoalJson("full_card").contains("\"items\": 25"));
    }

    // ---- M39/M40：主模组默认项（奖励箱替换 + 单物品奖励箱 + 更小群系 + 样板权重）--------

    @Test
    void mainModDefaultsAddLootChestAndBiomeSize() {
        String out = GameplayPreLaunch.applyMainModDefaults("arrivalRandomY=true\n", true);
        assertTrue(out.contains("loot.chestSwap=true"), out);
        assertTrue(out.contains("loot.singleItem=true"), out);
        assertTrue(out.contains("loot.singleItemBiomeShare=500"), out);
        assertTrue(out.contains("biome.size.min=256"), out);
        assertTrue(out.contains("biome.size.max=512"), out);
        assertTrue(out.contains("bedAndAnchorRespawn=true"), out);
        assertTrue(out.contains("arrivalRandomY=true"), "原有键必须保留: " + out);
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(out, true), out);
        assertTrue(out.contains("plan.mode=weighted"), out);
        assertTrue(out.contains("plan.weight.surface=6"), out);
        assertTrue(out.contains("plan.weight.caves=6"), out);
        assertTrue(out.contains("plan.weight.floating=6"), out);
        assertTrue(out.contains("plan.weight.void=0"), out);
        assertTrue(out.contains("plan.weight.flat=0"), out);
        assertTrue(out.contains("plan.weight.noodle=3"), out);
        assertTrue(out.contains("plan.weight.linePlane=2"), out);
        assertTrue(out.contains("plan.weight.packed=2"), "M40 packed 权重必须注入: " + out);
    }

    @Test
    void mainModDefaultsOverwriteExistingValues() {
        String out = GameplayPreLaunch.applyMainModDefaults(
                "loot.chestSwap=false\nloot.singleItem=false\nbiome.size.min=1024\n"
                        + "biome.size.max=1024\n", false);
        assertTrue(out.contains("loot.chestSwap=true"), out);
        assertTrue(out.contains("loot.singleItem=true"), out);
        assertTrue(out.contains("biome.size.min=256"), out);
        assertTrue(out.contains("biome.size.max=512"), out);
        assertFalse(out.contains("biome.size.min=1024"), out);
        assertFalse(out.contains("loot.singleItem=false"), out);
        // enableBedAndAnchor=false 时不应再写床/重生锚键（沿用旧行为）。
        assertFalse(out.contains("bedAndAnchorRespawn=true"), out);
    }

    @Test
    void mainModDefaultsAreIdempotentAndDetected() {
        String once = GameplayPreLaunch.applyMainModDefaults("", true);
        assertEquals(once, GameplayPreLaunch.applyMainModDefaults(once, true));
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(once, true));
        assertFalse(GameplayPreLaunch.isMainModDefaultsSet("", true));
        assertFalse(GameplayPreLaunch.isMainModDefaultsSet("loot.chestSwap=false\n", true));
        assertFalse(GameplayPreLaunch.isMainModDefaultsSet(
                "loot.chestSwap=true\nbiome.size.min=256\nbiome.size.max=512\n", false));
        // M40：缺 loot.singleItem / packed 权重时不应被判定为目标状态。
        assertFalse(GameplayPreLaunch.isMainModDefaultsSet(
                "loot.chestSwap=true\nbiome.size.min=256\nbiome.size.max=512\n"
                        + "loot.singleItemBiomeShare=500\n", false));
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(once, false));
    }

    @Test
    void mainModDefaultsRejectWrongBiomeSize() {
        String out = GameplayPreLaunch.applyMainModDefaults(
                "loot.chestSwap=true\nbiome.size.min=384\nbiome.size.max=512\n", false);
        assertTrue(out.contains("biome.size.min=256"), out);
    }

    // ---- Gameplay 默认样板权重与已有配置迁移 ----

    @Test
    void migrateOnlyTheGeneratedWeightNotesAndRespectTheLastAssignment() {
        String old = "# M39b/M40 权重（gameplay 默认）：surface(+amplified)=caves=floating=2*noodle=3*void=3*lineplane，"
                + "另加 packed void 权重 2；归一化 8 路 22/22/22/11/7/7/7（flat=0）。"
                + "主模组需 plan.mode=weighted；改这里即可整体改比例";
        String source = old + "\r\nplan.mode=weighted\r\n\r\n" + old + "\r\nplan.weight.caves=6\r\n"
                + old + " 自用\r\nplan.weight.caves : 77\r\nplan.weight.surface=\r\n"
                + "plan.weight.inverted=10\r\n";
        String output = GameplayPreLaunch.applyMainModDefaults(source, false);
        assertFalse(output.contains(old + "\r\n"));
        assertTrue(output.contains(old + " 自用\r\n"));
        assertTrue(output.contains("plan.weight.surface=6\r\nplan.weight.inverted=10"));
        assertEquals("77", GameplayPreLaunch.planDefaults(output).get("plan.weight.caves"));
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(output, false));
        assertEquals(output, GameplayPreLaunch.applyMainModDefaults(output, false));
        assertFalse(GameplayPreLaunch.isMainModDefaultsSet(output + "\n" + old, false));
    }

    @Test
    void newWorldWeightsKeepTotalAndPreserveExplicitOverrides() {
        var defaults = GameplayPreLaunch.planDefaults(null);
        assertEquals("2", defaults.get("plan.weight.megastructure"));
        assertEquals("0", defaults.get("plan.weight.void"));
        assertEquals("2", defaults.get("plan.weight.packed"));
        assertEquals(27, defaults.entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("plan.weight."))
                .mapToInt(entry -> Integer.parseInt(entry.getValue())).sum());

        String custom = "plan.mode=weighted\nplan.weight.void=2\nplan.weight.megastructure=0\n";
        String once = GameplayPreLaunch.applyMainModDefaults(custom, true);
        var restored = GameplayPreLaunch.planDefaults(once);
        assertEquals("2", restored.get("plan.weight.void"));
        assertEquals("0", restored.get("plan.weight.megastructure"));
        assertEquals(once, GameplayPreLaunch.applyMainModDefaults(once, true));
    }

    @Test
    void weightedTemplatesSurviveSubsequentLaunchesAndCanRunTheNewWorldAlone() {
        String first = GameplayPreLaunch.applyMainModDefaults("", true);
        assertTrue(first.contains("plan.weight.megastructure=2"));
        assertTrue(first.contains("plan.weight.inverted=0"));
        String custom = first.replaceAll("(?m)^plan[.]weight[.](\\w+)=\\d+$", "plan.weight.$1=0")
                .replace("plan.weight.megastructure=0", "plan.weight.megastructure=1");
        var settings = GameplayPreLaunch.planDefaults(custom);
        assertEquals(11, settings.size());
        assertEquals("1", settings.get("plan.weight.megastructure"));
        assertTrue(settings.entrySet().stream().filter(entry -> entry.getKey().startsWith("plan.weight."))
                .filter(entry -> !entry.getKey().equals("plan.weight.megastructure"))
                .allMatch(entry -> entry.getValue().equals("0")));
        assertEquals(custom, GameplayPreLaunch.applyMainModDefaults(custom, true));
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(custom, true));
    }

    @Test
    void updateOnlyMissingOrInvalidWeightsAndRespectOptInsDuringMigration() {
        String weighted = "plan.mode=weighted\nplan.weight.caves=15\nplan.weight.noodle=-1\n"
                + "plan.weight.inverted=3\nplan.weight.flat=bad\nplan.weight.surface=1001\n";
        String patch = GameplayPreLaunch.applyMainModDefaults(weighted, false);
        assertTrue(patch.contains("plan.weight.caves=15"));
        assertTrue(patch.contains("plan.weight.noodle=3"));
        assertTrue(patch.contains("plan.weight.flat=0"));
        assertTrue(patch.contains("plan.weight.surface=6"));
        assertTrue(patch.contains("plan.weight.megastructure=2"));
        assertTrue(patch.contains("plan.weight.inverted=3"));
        assertEquals(patch, GameplayPreLaunch.applyMainModDefaults(patch, false));
        String legacy = "plan.mode=legacy\nplan.weight.surface=333\nplan.weight.inverted=7\n";
        assertEquals("7", GameplayPreLaunch.planDefaults(legacy).get("plan.weight.inverted"));
        assertEquals("6", GameplayPreLaunch.planDefaults(legacy).get("plan.weight.surface"));
    }

    @Test
    void mainModPlanWeightsOverwriteOldValues() {
        String out = GameplayPreLaunch.applyMainModDefaults(
                "plan.mode=legacy\nplan.weight.surface=333\nplan.weight.caves=333\n"
                        + "plan.weight.packed=0\n", false);
        assertTrue(out.contains("plan.mode=weighted"), out);
        assertTrue(out.contains("plan.weight.surface=6"), out);
        assertTrue(out.contains("plan.weight.caves=6"), out);
        assertTrue(out.contains("plan.weight.packed=2"), "M40 packed 权重要从旧值改成 2: " + out);
        assertFalse(out.contains("plan.weight.surface=333"), out);
        assertFalse(out.contains("plan.weight.packed=0"), out);
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(out, false));
    }

    @Test
    void packedPoolUpgradesMissingAndLegacyButPreservesCustom() {
        String expected = "trial_chambers,mineshaft,stronghold,fortress,bastion_remnant,"
                + "ancient_city,end_city,mansion,monument";
        String added = GameplayPreLaunch.upgradePackedPoolProperty("plan.mode=weighted\n");
        assertTrue(added.contains("packed.structurePool=" + expected), added);
        assertTrue(GameplayPreLaunch.isPackedPoolUpgradedOrCustom(added));

        String legacy = "plan.mode=weighted\npacked.structurePool=trial_chambers,mineshaft,stronghold\n";
        assertFalse(GameplayPreLaunch.isPackedPoolUpgradedOrCustom(legacy));
        String upgradedLegacy = GameplayPreLaunch.upgradePackedPoolProperty(legacy);
        assertTrue(upgradedLegacy.contains("packed.structurePool=" + expected), upgradedLegacy);
        assertFalse(upgradedLegacy.contains("=trial_chambers,mineshaft,stronghold\n"), upgradedLegacy);

        String spacedLegacy = "packed.structurePool= trial_chambers, mineshaft, stronghold \n";
        assertFalse(GameplayPreLaunch.isPackedPoolUpgradedOrCustom(spacedLegacy));
        assertTrue(GameplayPreLaunch.upgradePackedPoolProperty(spacedLegacy)
                .contains("packed.structurePool=" + expected));

        String custom = "packed.structurePool=fortress,end_city\n";
        assertTrue(GameplayPreLaunch.isPackedPoolUpgradedOrCustom(custom));
        assertEquals(custom, GameplayPreLaunch.upgradePackedPoolProperty(custom));

        String fullCustom = GameplayPreLaunch.applyMainModDefaults(custom, false);
        assertTrue(fullCustom.contains("packed.structurePool=fortress,end_city"), fullCustom);
        assertTrue(GameplayPreLaunch.isMainModDefaultsSet(fullCustom, false));
    }
}
