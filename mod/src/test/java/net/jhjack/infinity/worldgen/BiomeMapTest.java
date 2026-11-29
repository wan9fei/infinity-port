package net.jhjack.infinity.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link BiomeMap}: the real resource must contain the expected 1.16 → 26.3 mapping, and
 * the hand written reader must fail loudly (instead of silently returning a partial map) on
 * malformed input.
 */
class BiomeMapTest {

    @Test
    @DisplayName("the packaged resource maps the 81 vanilla ids and the three mod ids")
    void packagedResourceIsComplete() {
        Map<Integer, String> entries = BiomeMap.entries();
        // 07-biome-map.json: count 81, mapped 81, unmapped 0.
        assertEquals(81, entries.size(), "unexpected entry count in biome_map.json");
        assertEquals(81, BiomeMap.size());

        // Spot checks straight from docs/research/07-biome-map.json.
        assertEquals("minecraft:ocean", BiomeMap.keyFor(0));
        assertEquals("minecraft:plains", BiomeMap.keyFor(1));
        assertEquals("minecraft:desert", BiomeMap.keyFor(2));
        assertEquals("minecraft:windswept_hills", BiomeMap.keyFor(3));   // 1.16 "mountains"
        assertEquals("minecraft:snowy_plains", BiomeMap.keyFor(12));     // 1.16 "snowy_tundra"
        assertEquals("minecraft:nether_wastes", BiomeMap.keyFor(8));
        assertEquals("minecraft:the_end", BiomeMap.keyFor(9));

        // MOD_BIOME_TODO: between/shapes/busy (173/174/175) are not registered in M2 and are
        // remapped to plains inside the resource.
        assertEquals("minecraft:plains", BiomeMap.keyFor(173));
        assertEquals("minecraft:plains", BiomeMap.keyFor(174));
        assertEquals("minecraft:plains", BiomeMap.keyFor(175));
        assertTrue(BiomeMap.isMapped(173), "the remapped mod biome must still be an explicit entry");
        assertFalse(BiomeMap.entries().containsValue("infinity:between"));
        assertFalse(BiomeMap.entries().containsValue("infinity:shapes"));
        assertFalse(BiomeMap.entries().containsValue("infinity:busy"));

        // Every value is a resolvable-looking resource key.
        for (Map.Entry<Integer, String> entry : entries.entrySet()) {
            String key = entry.getValue();
            assertTrue(key.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+"), "bad key " + key);
            assertTrue(key.startsWith("minecraft:"), "M2 only supports vanilla biomes, got " + key);
        }
        System.out.println("BIOME_MAP entries=" + entries.size()
                + " vanilla=" + entries.values().stream().filter(k -> k.startsWith("minecraft:")).count());
    }

    @Test
    @DisplayName("a 20w14 biome id outside the map falls back deterministically")
    void unknownIdsFallBack() {
        // DimensionSpec#biomeIds holds arbitrary abs(nextInt()) values, so most ids are unknown.
        // 20w14 generates a random biome per unknown id; we approximate with a deterministic pick
        // from the mapped vanilla set (never null, never outside the map's values).
        String a = BiomeMap.keyFor(123456789);
        String b = BiomeMap.keyFor(123456789);
        assertEquals(a, b, "fallback must be deterministic");
        assertTrue(BiomeMap.entries().containsValue(a), "fallback must be a mapped biome: " + a);
        assertFalse(BiomeMap.isMapped(123456789));
        assertTrue(BiomeMap.entries().containsValue(BiomeMap.keyFor(82)));
        assertTrue(BiomeMap.entries().containsValue(BiomeMap.keyFor(-1)));
    }

    @Test
    @DisplayName("the reader rejects a document without entries")
    void emptyDocumentIsRejected() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> BiomeMap.parseEntries("{\"entries\":[]}", "test"));
        assertTrue(error.getMessage().contains("no entries"), error.getMessage());
    }

    @Test
    @DisplayName("the reader rejects an entry without new_key and one with a bad key")
    void malformedEntriesAreRejected() {
        IllegalArgumentException missingKey = assertThrows(IllegalArgumentException.class,
                () -> BiomeMap.parseEntries("{\"entries\":[{\"old_id\":1}]}", "test"));
        assertTrue(missingKey.getMessage().contains("no \"new_key\""), missingKey.getMessage());

        IllegalArgumentException badKey = assertThrows(IllegalArgumentException.class,
                () -> BiomeMap.parseEntries(
                        "{\"entries\":[{\"old_id\":1,\"new_key\":\"Not A Key\"}]}", "test"));
        assertTrue(badKey.getMessage().contains("not a namespace:path"), badKey.getMessage());
    }

    @Test
    @DisplayName("the reader keeps order and accepts negative ids")
    void parsesOrderAndNegativeIds() {
        Map<Integer, String> parsed = BiomeMap.parseEntries(
                "{\"entries\":["
                        + "{\"old_id\":5,\"old_name\":\"a\",\"new_key\":\"minecraft:a\"},"
                        + "{\"old_id\":-3,\"old_name\":\"b\",\"new_key\":\"minecraft:b\"},"
                        + "{\"old_id\":7,\"new_key\":\"infinity:c\"}"
                        + "],\"unmapped\":[]}",
                "test");
        assertEquals(List.of(5, -3, 7), List.copyOf(parsed.keySet()));
        assertEquals("minecraft:a", parsed.get(5));
        assertEquals("minecraft:b", parsed.get(-3));
        assertEquals("infinity:c", parsed.get(7));
    }
}
