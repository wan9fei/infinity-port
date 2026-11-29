package net.jhjack.gameplay.bingo;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CardLoreCountsTest {
    @Test void eachSomeCardDistinguishesCandidatesFromRequiredMembers() throws Exception {
        for (String suffix : new String[]{"2_4", "3_6", "4_8", "6_10", "8_16"}) {
            String goal = "rand_some_" + suffix;
            try (var in = getClass().getResourceAsStream("/data/infinity_bingo/yet-another-minecraft-bingo/objectives/" + goal + ".json")) {
                assertNotNull(in);
                var data = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                var lore = data.getAsJsonObject("display").getAsJsonArray("lore").get(0);
                var range = data.getAsJsonObject("min");
                for (int n = range.get("min").getAsInt(); n <= range.get("max").getAsInt(); n++) {
                    int p = CompositeGoalRandomizer.someOfPoolSize(n, 1304);
                    String json = CardLoreCounts.resolve("infinity_bingo:" + goal, lore.toString(),
                            Map.of("%min%", String.valueOf(n), "%max%", String.valueOf(p)));
                    assertEquals("本局候选 " + p + " 种，收集其中任意 " + n + " 种即可。",
                            JsonParser.parseString(json).getAsJsonObject().get("text").getAsString());
                }
            }
        }
    }

    @Test void preservesStyleAndUnknownTokensAndUsesOnlyProvidedNumericCounts() {
        String json = "{\"text\":\"%min%/%min%/%max%/%other%\",\"bold\":true}";
        var substitutions = Map.of("%min%", "3", "%max%", "not a count", "%other%", "x");
        assertEquals(json.replace("%min%", "3"), CardLoreCounts.resolve("infinity_bingo:kill_blaze", json, substitutions));
        assertEquals(json, CardLoreCounts.resolve("other:goal", json, substitutions));
        assertEquals(json, CardLoreCounts.resolve("infinity_bingo:goal", json, Map.of()));
    }
}
