package net.jhjack.infinity.content;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalizedItemNamesTest {
    private static JsonObject language(String locale) throws IOException {
        try (var input = LocalizedItemNamesTest.class.getResourceAsStream("/assets/infinity/lang/" + locale + ".json")) {
            assertNotNull(input, locale);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void allInfinityItemsAndBlocksHaveChineseNames() throws IOException {
        var keys = language("en_us").keySet();
        for (String locale : List.of("zh_cn", "zh_tw")) {
            var translations = language(locale);
            for (String key : keys) {
                if (!key.startsWith("block.") && !key.startsWith("item.")) continue;
                assertTrue(translations.has(key), locale + " " + key);
                assertFalse(translations.get(key).getAsString().isBlank(), key);
            }
        }
        assertEquals("下界合金楼梯", language("zh_cn").get("block.infinity.netherite_stairs").getAsString());
    }
}
