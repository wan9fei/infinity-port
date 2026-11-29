package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link GameruleDiff} 的纯逻辑测试（changed/unchanged/missing/currentOnly/规范化）。 */
class GameruleDiffTest {

    private static final String PRESET_JSON = """
            {
              "baseline": {
                "keep_inventory": true,
                "fire_spread_radius_around_player": 128,
                "random_tick_speed": 3,
                "pvp": false
              },
              "overrides": {
                "fire_spread_radius_around_player": -1
              }
            }
            """;

    private static GamerulePreset preset() {
        return GamerulePreset.parse(PRESET_JSON);
    }

    @Test
    void detectsChangedUnchangedAndMissing() {
        Map<String, String> current = new LinkedHashMap<>();
        current.put("keep_inventory", "false"); // changed
        current.put("fire_spread_radius_around_player", "128"); // changed (preset -1)
        current.put("random_tick_speed", "3"); // unchanged
        // pvp missing in this level
        GameruleDiff diff = GameruleDiff.diff(preset(), current);
        assertEquals(2, diff.changed());
        assertEquals(1, diff.unchanged());
        assertEquals(1, diff.missingInLevel().size());
        assertEquals("pvp", diff.missingInLevel().get(0));
        assertEquals("fire_spread_radius_around_player", diff.changes().get(1).id());
        assertEquals("-1", diff.changes().get(1).desired());
        assertEquals("128", diff.changes().get(1).current());
    }

    @Test
    void reportsCurrentOnlyRulesThatPresetDoesNotCover() {
        Map<String, String> current = new LinkedHashMap<>();
        current.put("keep_inventory", "true");
        current.put("fire_spread_radius_around_player", "-1");
        current.put("random_tick_speed", "3");
        current.put("pvp", "true");
        current.put("max_minecart_speed", "4"); // 26.3 新规则，远程快照没有
        GameruleDiff diff = GameruleDiff.diff(preset(), current);
        assertEquals(1, diff.changed()); // pvp false -> true
        assertEquals(3, diff.unchanged());
        assertTrue(diff.currentOnly().contains("max_minecart_speed"));
    }

    @Test
    void emptyCurrentMeansEverythingMissing() {
        GameruleDiff diff = GameruleDiff.diff(preset(), Map.of());
        assertEquals(0, diff.changed());
        assertEquals(0, diff.unchanged());
        assertEquals(4, diff.missingInLevel().size());
    }

    @Test
    void nullCurrentIsTreatedAsEmpty() {
        GameruleDiff diff = GameruleDiff.diff(preset(), null);
        assertEquals(4, diff.missingInLevel().size());
    }

    @Test
    void normalizesBooleanCaseAndIntegerLeadingZeros() {
        Map<String, String> current = new LinkedHashMap<>();
        current.put("keep_inventory", "TRUE");
        current.put("fire_spread_radius_around_player", "-1");
        current.put("random_tick_speed", "003");
        current.put("pvp", "false");
        GameruleDiff diff = GameruleDiff.diff(preset(), current);
        assertEquals(0, diff.changed());
        assertEquals(4, diff.unchanged());
    }

    @Test
    void illegalCurrentValueCountsAsChanged() {
        Map<String, String> current = new LinkedHashMap<>();
        current.put("keep_inventory", "yes");
        current.put("fire_spread_radius_around_player", "-1");
        current.put("random_tick_speed", "3");
        current.put("pvp", "false");
        GameruleDiff diff = GameruleDiff.diff(preset(), current);
        assertEquals(1, diff.changed());
        assertEquals("keep_inventory", diff.changes().get(0).id());
    }

    @Test
    void fireSpreadOverrideWinsOverRemoteBaseline() {
        GamerulePreset preset = preset();
        assertEquals("-1", preset.get("fire_spread_radius_around_player").serialized());
        Map<String, String> current = Map.of("fire_spread_radius_around_player", "128");
        GameruleDiff diff = GameruleDiff.diff(preset, current);
        assertEquals(1, diff.changed());
    }
}
