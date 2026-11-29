package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link GameplayDefaultsPreset} 的真实资源加载 + 缺文件/空文件/非法文件测试。 */
class GameplayDefaultsPresetLoaderTest {

    @Test
    void loadsRealJarResources() {
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.classpathReader(GameplayDefaultsPreset.class));
        assertTrue(preset.hasAnyUsable());
        assertTrue(preset.gamerulesSection().usable(), "gamerules.json 应可用");
        assertTrue(preset.relaySection().usable(), "relay-survival.json 应可用");
        assertTrue(preset.gameplaySection().usable(), "infinity-gameplay.json 应可用");
        assertTrue(preset.gameOptionsSection().usable(), "game-options.json 应可用");
        assertTrue(preset.serverPropertiesSection().usable(), "server.properties 应可用");

        GamerulePreset rules = preset.gamerules();
        assertNotNull(rules);
        assertEquals(56, rules.baselineCount());
        assertEquals(1, rules.overrideCount());
        assertEquals(-1, rules.get("fire_spread_radius_around_player").asInt());
        assertEquals("true", rules.get("keep_inventory").serialized());

        Map<String, String> props = preset.serverPropertyKeys();
        assertNotNull(props);
        assertEquals("hard", props.get("difficulty"));
        assertEquals("true", props.get("online-mode"));
        assertEquals("12", props.get("view-distance"));
        assertEquals("10", props.get("simulation-distance"));
        assertFalse(props.containsKey("server-port"));
        assertFalse(props.containsKey("rcon.password"));
        assertFalse(props.containsKey("motd"));
        assertFalse(props.containsKey("level-seed"));
        assertFalse(props.containsKey("white-list"));
        assertFalse(props.containsKey("management-server-secret"));
        assertTrue(props.keySet().stream().noneMatch(k -> k.startsWith("resource-pack")));
    }

    @Test
    void realGameplayPresetHasSoloTurnSeconds300AndRecipeBookOn() {
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.classpathReader(GameplayDefaultsPreset.class));
        assertTrue(preset.gameplaySection().usable());
        assertEquals(300, JsonMerge.parse(preset.gameplaySection().text())
                .getAsJsonObject("relay").get("soloTurnSeconds").getAsInt());
        assertEquals(300, JsonMerge.parse(preset.relaySection().text())
                .get("baseTurnSeconds").getAsInt());
        assertEquals(true, JsonMerge.parse(preset.gameplaySection().text())
                .getAsJsonObject("recipeBook").get("unlockAllOnGameStart").getAsBoolean());
        assertEquals(true, JsonMerge.parse(preset.gameplaySection().text())
                .getAsJsonObject("recipeBook").get("unlockAllForLateJoiners").getAsBoolean());
    }

    @Test
    void missingEverythingIsReportedNotThrown() {
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(name -> null);
        assertFalse(preset.hasAnyUsable());
        assertEquals(GameplayDefaultsPreset.State.MISSING, preset.gamerulesSection().state());
        assertEquals(GameplayDefaultsPreset.State.MISSING, preset.relaySection().state());
        assertEquals(GameplayDefaultsPreset.State.MISSING, preset.gameplaySection().state());
        assertEquals(GameplayDefaultsPreset.State.MISSING, preset.gameOptionsSection().state());
        assertEquals(GameplayDefaultsPreset.State.MISSING, preset.serverPropertiesSection().state());
        assertNull(preset.gamerules());
        assertNull(preset.serverPropertyKeys());
    }

    @Test
    void emptyFilesAreReportedAsEmpty() {
        Map<String, String> resources = GameplayDefaultsPreset.resourceMap(
                GameplayDefaultsPreset.GAMERULES, "  ",
                GameplayDefaultsPreset.RELAY, "",
                GameplayDefaultsPreset.GAMEPLAY, "\n",
                GameplayDefaultsPreset.GAME_OPTIONS, "",
                GameplayDefaultsPreset.SERVER_PROPERTIES, "\r\n");
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.mapReader(resources));
        assertFalse(preset.hasAnyUsable());
        assertEquals(GameplayDefaultsPreset.State.EMPTY, preset.gamerulesSection().state());
        assertEquals(GameplayDefaultsPreset.State.EMPTY, preset.relaySection().state());
        assertEquals(GameplayDefaultsPreset.State.EMPTY, preset.gameplaySection().state());
        assertEquals(GameplayDefaultsPreset.State.EMPTY, preset.gameOptionsSection().state());
        assertEquals(GameplayDefaultsPreset.State.EMPTY, preset.serverPropertiesSection().state());
    }

    @Test
    void invalidJsonIsReportedAsInvalid() {
        Map<String, String> resources = GameplayDefaultsPreset.resourceMap(
                GameplayDefaultsPreset.GAMERULES, "{\"baseline\":{\"pvp\":\"nope\"}}",
                GameplayDefaultsPreset.RELAY, "{not json",
                GameplayDefaultsPreset.GAMEPLAY, "{\"relay\":{\"soloTurnSeconds\":\"x\"}}",
                GameplayDefaultsPreset.GAME_OPTIONS, "{}",
                GameplayDefaultsPreset.SERVER_PROPERTIES, "# only comments\n");
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.mapReader(resources));
        assertEquals(GameplayDefaultsPreset.State.INVALID, preset.gamerulesSection().state());
        assertEquals(GameplayDefaultsPreset.State.INVALID, preset.relaySection().state());
        assertEquals(GameplayDefaultsPreset.State.INVALID, preset.gameplaySection().state());
        assertEquals(GameplayDefaultsPreset.State.INVALID, preset.gameOptionsSection().state());
        assertEquals(GameplayDefaultsPreset.State.INVALID, preset.serverPropertiesSection().state());
    }

    @Test
    void readerExceptionIsReportedAsMissingWithWarning() {
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(name -> {
            throw new java.io.IOException("boom");
        });
        assertFalse(preset.hasAnyUsable());
        assertFalse(preset.warnings().isEmpty());
        assertTrue(preset.warnings().get(0).contains("boom"));
    }

    @Test
    void hostSpecificKeysInPresetAreFilteredAtLoad() {
        Map<String, String> resources = GameplayDefaultsPreset.resourceMap(
                GameplayDefaultsPreset.GAMERULES, "{\"keep_inventory\":true}",
                GameplayDefaultsPreset.RELAY, "{\"baseTurnSeconds\":300}",
                GameplayDefaultsPreset.GAMEPLAY,
                "{\"relay\":{\"soloTurnSeconds\":300},\"recipeBook\":{\"unlockAllOnGameStart\":true}}",
                GameplayDefaultsPreset.GAME_OPTIONS, "{\"winCondition\":{\"cards\":1},\"cards\":[]}",
                GameplayDefaultsPreset.SERVER_PROPERTIES,
                "server-port=25565\nrcon.password=example-password\nmotd=example-motd\ndifficulty=hard\n");
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.mapReader(resources));
        assertTrue(preset.serverPropertiesSection().usable());
        Map<String, String> keys = preset.serverPropertyKeys();
        assertEquals(1, keys.size());
        assertEquals("hard", keys.get("difficulty"));
        assertTrue(preset.warnings().stream().anyMatch(w -> w.contains("host/secret")));
    }

    @Test
    void describeListsEverySection() {
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.classpathReader(GameplayDefaultsPreset.class));
        String text = preset.describe();
        for (String name : new String[] {"gamerules.json", "relay-survival.json",
                "infinity-gameplay.json", "game-options.json", "server.properties"}) {
            assertTrue(text.contains(name), name + " 应出现在摘要里");
        }
        assertTrue(text.contains("OK"));
    }
}
