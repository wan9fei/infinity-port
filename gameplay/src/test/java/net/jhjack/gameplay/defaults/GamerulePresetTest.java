package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link GamerulePreset} 解析/基线+覆盖合并的纯逻辑测试。 */
class GamerulePresetTest {

    private static final String STRUCTURED = """
            {
              "$comment": "docs only",
              "baseline": {
                "keep_inventory": true,
                "fire_spread_radius_around_player": 128,
                "random_tick_speed": 3,
                "pvp": true
              },
              "overrides": {
                "fire_spread_radius_around_player": -1
              }
            }
            """;

    @Test
    void parsesStructuredPresetAndAppliesOverride() {
        GamerulePreset preset = GamerulePreset.parse(STRUCTURED);
        assertEquals(4, preset.size());
        assertEquals(4, preset.baselineCount());
        assertEquals(1, preset.overrideCount());
        assertEquals(1, preset.overridesThatActuallyChanged());
        assertEquals("-1", preset.get("fire_spread_radius_around_player").serialized());
        assertEquals(GamerulePreset.Kind.INTEGER,
                preset.get("fire_spread_radius_around_player").kind());
        assertEquals("true", preset.get("keep_inventory").serialized());
        assertEquals("3", preset.get("random_tick_speed").serialized());
    }

    @Test
    void overrideThatDoesNotChangeValueIsReportedSeparately() {
        String json = "{\"baseline\":{\"pvp\":true},\"overrides\":{\"pvp\":true}}";
        GamerulePreset preset = GamerulePreset.parse(json);
        assertEquals(1, preset.overrideCount());
        assertEquals(0, preset.overridesThatActuallyChanged());
    }

    @Test
    void flatObjectIsTreatedAsBaseline() {
        GamerulePreset preset = GamerulePreset.parse(
                "{\"keep_inventory\": true, \"random_tick_speed\": 3}");
        assertEquals(2, preset.size());
        assertEquals(0, preset.overrideCount());
        assertTrue(preset.get("keep_inventory").asBoolean());
        assertEquals(3, preset.get("random_tick_speed").asInt());
    }

    @Test
    void commentFieldsAreIgnored() {
        GamerulePreset preset = GamerulePreset.parse("{\"$comment\":\"x\",\"keep_inventory\":true}");
        assertEquals(1, preset.size());
        assertFalse(preset.rules().containsKey("$comment"));
    }

    @Test
    void rejectsDecimalNumbers() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> GamerulePreset.parse(
                        "{\"baseline\":{\"fire_spread_radius_around_player\": 1.5}}"));
        assertTrue(error.getMessage().contains("整数"));
    }

    @Test
    void rejectsStringValuesAndNestedObjects() {
        assertThrows(IllegalArgumentException.class,
                () -> GamerulePreset.parse("{\"baseline\":{\"pvp\":\"true\"}}"));
        assertThrows(IllegalArgumentException.class,
                () -> GamerulePreset.parse("{\"baseline\":{\"pvp\":{\"x\":1}}}"));
    }

    @Test
    void rejectsInvalidRuleId() {
        assertThrows(IllegalArgumentException.class,
                () -> GamerulePreset.parse("{\"baseline\":{\"Bad Id\":true}}"));
    }

    @Test
    void rejectsEmptyOrBlankAndNonObject() {
        assertThrows(IllegalArgumentException.class, () -> GamerulePreset.parse(""));
        assertThrows(IllegalArgumentException.class, () -> GamerulePreset.parse("   "));
        assertThrows(IllegalArgumentException.class, () -> GamerulePreset.parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> GamerulePreset.parse("{}"));
        assertThrows(IllegalArgumentException.class, () -> GamerulePreset.parse("not json"));
    }

    @Test
    void rejectsIntOverflow() {
        assertThrows(IllegalArgumentException.class,
                () -> GamerulePreset.parse("{\"baseline\":{\"x\":2147483648}}"));
    }

    @Test
    void describeMentionsCounts() {
        GamerulePreset preset = GamerulePreset.parse(STRUCTURED);
        String text = preset.describe();
        assertNotNull(text);
        assertTrue(text.contains("4 条基线"));
        assertTrue(text.contains("1 条覆盖"));
        assertTrue(text.contains("实际改动 1 条"));
    }
}
