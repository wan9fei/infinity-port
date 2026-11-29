package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link PropertiesMerge} 的纯逻辑测试：保未知键/注释、幂等、host 键防御、换行风格。 */
class PropertiesMergeTest {

    private static Map<String, String> preset(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(kv[i], kv[i + 1]);
        }
        return map;
    }

    @Test
    void mergesOnlyTargetKeysAndPreservesUnknownKeysAndComments() {
        String existing = """
                # header comment
                server-port=25566
                rcon.password=example-password
                motd=my server
                difficulty=easy
                view-distance=8
                custom-mod-key=keep-me
                """;
        PropertiesMerge.Result result = PropertiesMerge.merge(existing,
                preset("difficulty", "hard", "view-distance", "12", "pvp", "true"));
        assertEquals(2, result.changed());
        assertEquals(1, result.added());
        assertEquals(0, result.unchanged());
        String text = result.text();
        assertTrue(text.contains("server-port=25566"));
        assertTrue(text.contains("rcon.password=example-password"));
        assertTrue(text.contains("motd=my server"));
        assertTrue(text.contains("# header comment"));
        assertTrue(text.contains("custom-mod-key=keep-me"));
        assertTrue(text.contains("difficulty=hard"));
        assertTrue(text.contains("view-distance=12"));
        assertTrue(text.endsWith("pvp=true\n"));
    }

    @Test
    void unchangedCountOnlyCountsDesiredKeysAlreadyMatching() {
        String existing = "difficulty=hard\nview-distance=12\npvp=true\n";
        Map<String, String> desired = preset("difficulty", "hard", "view-distance", "12",
                "pvp", "true");
        PropertiesMerge.Result result = PropertiesMerge.merge(existing, desired);
        assertFalse(result.hasChanges());
        assertEquals(3, result.unchanged());
        assertEquals(0, result.changed());
        assertEquals(0, result.added());
        assertEquals(existing, result.text(), "无变化时必须原样返回（命令层据此不写文件）");
    }

    @Test
    void idempotentSecondMergeHasNoChanges() {
        String existing = "difficulty=easy\n";
        Map<String, String> desired = preset("difficulty", "hard", "pvp", "true");
        PropertiesMerge.Result first = PropertiesMerge.merge(existing, desired);
        PropertiesMerge.Result second = PropertiesMerge.merge(first.text(), desired);
        assertFalse(second.hasChanges());
        assertEquals(first.text(), second.text());
    }

    @Test
    void preservesCrlfLineEndings() {
        String existing = "difficulty=easy\r\ncustom=1\r\n";
        PropertiesMerge.Result result = PropertiesMerge.merge(existing, preset("difficulty", "hard"));
        assertTrue(result.text().contains("\r\n"));
        assertFalse(result.text().replace("\r\n", "").contains("\n"));
        assertTrue(result.text().startsWith("difficulty=hard\r\n"));
    }

    @Test
    void existingFileWithoutTrailingNewlineStaysWithout() {
        String existing = "difficulty=easy";
        PropertiesMerge.Result result = PropertiesMerge.merge(existing, preset("pvp", "true"));
        assertTrue(result.text().startsWith("difficulty=easy\npvp=true"));
        assertFalse(result.text().endsWith("\n"));
    }

    @Test
    void emptyExistingCreatesAllKeys() {
        PropertiesMerge.Result result = PropertiesMerge.merge("",
                preset("difficulty", "hard", "view-distance", "12"));
        assertEquals(2, result.added());
        assertEquals("difficulty=hard\nview-distance=12\n", result.text());
    }

    @Test
    void duplicateKeysKeepLastValueAndDropEarlierDuplicates() {
        String existing = "difficulty=easy\ndifficulty=normal\npvp=true\n";
        PropertiesMerge.Result result = PropertiesMerge.merge(existing, preset("difficulty", "hard"));
        assertEquals(1, result.changed());
        assertFalse(result.removedDuplicates().isEmpty());
        assertEquals("difficulty=hard\npvp=true\n", result.text().replace("\r\n", "\n"));
    }

    @Test
    void hostSpecificKeysAreFilteredFromPreset() {
        Map<String, String> raw = preset(
                "server-port", "25565",
                "server-ip", "1.2.3.4",
                "rcon.port", "25575",
                "rcon.password", "pw",
                "motd", "secret",
                "level-seed", "12345",
                "white-list", "true",
                "management-server-secret", "sk",
                "resource-pack", "http://x",
                "resource-pack-sha1", "abc",
                "difficulty", "hard");
        PropertiesMerge.Sanitized sanitized = PropertiesMerge.sanitizePreset(raw);
        assertEquals(1, sanitized.keys().size());
        assertEquals("hard", sanitized.keys().get("difficulty"));
        assertEquals(10, sanitized.skippedHostKeys().size());
    }

    @Test
    void isHostSpecificMatchesExactKeysAndPrefixes() {
        assertTrue(PropertiesMerge.isHostSpecific("server-port"));
        assertTrue(PropertiesMerge.isHostSpecific("SERVER-PORT"));
        assertTrue(PropertiesMerge.isHostSpecific("rcon.password"));
        assertTrue(PropertiesMerge.isHostSpecific("management-server-secret"));
        assertTrue(PropertiesMerge.isHostSpecific("resource-pack-sha1"));
        assertTrue(PropertiesMerge.isHostSpecific("text-filtering-config"));
        assertFalse(PropertiesMerge.isHostSpecific("difficulty"));
        assertFalse(PropertiesMerge.isHostSpecific("view-distance"));
        assertFalse(PropertiesMerge.isHostSpecific("status-heartbeat-interval"));
    }

    @Test
    void parsePresetSkipsCommentsAndUnescapesColon() {
        String text = """
                # comment
                difficulty=hard
                level-type=minecraft\\:normal
                """;
        Map<String, String> parsed = PropertiesMerge.parsePreset(text);
        assertEquals(2, parsed.size());
        assertEquals("hard", parsed.get("difficulty"));
        assertEquals("minecraft:normal", parsed.get("level-type"));
    }

    @Test
    void realServerPropertiesSubsetMergesIntoRunFileWithoutTouchingSecrets() {
        String existing = """
                #Minecraft server properties
                server-port=25566
                rcon.port=25576
                rcon.password=example-password
                online-mode=false
                difficulty=easy
                """;
        GameplayDefaultsPreset preset = GameplayDefaultsPreset.load(
                GameplayDefaultsPreset.classpathReader(GameplayDefaultsPreset.class));
        PropertiesMerge.Result result = PropertiesMerge.merge(existing, preset.serverPropertyKeys());
        assertTrue(result.hasChanges());
        assertTrue(result.text().contains("server-port=25566"));
        assertTrue(result.text().contains("rcon.password=example-password"));
        assertTrue(result.text().contains("online-mode=true"));
        assertTrue(result.text().contains("difficulty=hard"));
        assertEquals(0, result.removedDuplicates().size());
    }
}
