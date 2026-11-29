package net.jhjack.infinity.worldgen.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure representation of the M42-A <b>dynamic single-item bonus chest loot table</b>:
 * {@link SingleItemLootTable#json(List)}.
 *
 * <p>The real table is decoded once by {@code SingleItemLootTable#current(registries)} through
 * {@code LootTable.DIRECT_CODEC} with the 26.3 {@code RegistryOps}; that decode needs the vanilla
 * registries and is therefore <b>not</b> unit-tested here (it is in the lead's runtime runbook). What
 * is testable - and what the shape of the table is defined by - is the JSON the decoder receives:
 * one {@code minecraft:chest} pool, {@code rolls=1}, and one explicit {@code weight=1}
 * {@code minecraft:item} entry per item of the bundled pool.
 *
 * <p>"count 1" is a property of 26.3's item entry, not a JSON field: {@code LootItem#createItemStack}
 * does {@code new ItemStack(item)} (26.3 {@code LootItem.java:38-39}) and a 26.3 item entry has no
 * {@code count}/{@code set_count} unless a function is attached; the tests therefore assert that no
 * entry carries a {@code functions}/{@code modifier}/{@code condition}/{@code quality} field. The
 * default weight of a 26.3 entry is 1 ({@code UniformContainerBase#DEFAULT_WEIGHT},
 * {@code UniformContainerBase.java:20}); the JSON still names {@code weight=1} explicitly so a reader
 * (or a future code change) cannot silently skew the uniform 1-in-1513 roll.
 */
class SingleItemLootTableTest {

    /** Kept in sync with {@link SingleItemPoolTest#BUNDLED_SIZE} and the generator's --check output. */
    private static final int BUNDLED_SIZE = 1513;

    private static JsonObject parse(String json) {
        JsonElement element = JsonParser.parseString(json);
        assertTrue(element.isJsonObject(), "the table JSON must be an object: " + json);
        return element.getAsJsonObject();
    }

    private static JsonObject onlyPool(String json) {
        JsonObject table = parse(json);
        JsonArray pools = table.getAsJsonArray("pools");
        assertNotNull(pools);
        assertEquals(1, pools.size(), "the single-item table has exactly one pool");
        return pools.get(0).getAsJsonObject();
    }

    @Test
    @DisplayName("the table JSON is one chest pool with one weight-1 item entry per bundled pool id")
    void jsonHasOnePoolWithTheWholeBundledPool() {
        SingleItemPool.Pool pool = LootTestSupport.bundledItemPool();
        assertEquals(BUNDLED_SIZE, pool.size(), "the bundled pool is the M40/M42-A 1513-id contract");
        String json = SingleItemLootTable.json(pool.items());

        JsonObject table = parse(json);
        assertEquals("minecraft:chest", table.get("type").getAsString(),
                "a chest may only be filled with the chest param set (LootContextParamSets#CHEST)");
        assertFalse(table.has("modifier"));
        assertFalse(table.has("random_sequence"),
                "a random_sequence would replace the deterministic per-chest seed");

        JsonObject poolJson = onlyPool(json);
        assertEquals(SingleItemLootTable.ROLLS, poolJson.get("rolls").getAsInt(),
                "exactly one roll => exactly one item per open");
        assertFalse(poolJson.has("bonus_rolls"), "luck must not add extra rolls");
        assertFalse(poolJson.has("condition"));
        assertFalse(poolJson.has("modifier"));

        JsonArray entries = poolJson.getAsJsonArray("entries");
        assertEquals(BUNDLED_SIZE, entries.size(),
                "one entry per survival-obtainable item of the bundled pool");
        List<String> names = new ArrayList<>(BUNDLED_SIZE);
        Set<String> unique = new HashSet<>(BUNDLED_SIZE);
        for (int i = 0; i < entries.size(); i++) {
            JsonObject entry = entries.get(i).getAsJsonObject();
            assertEquals("minecraft:item", entry.get("type").getAsString(),
                    "entry " + i + " must be an item entry");
            assertTrue(entry.has("name"), "item entry " + i + " must name its item");
            assertEquals(SingleItemLootTable.WEIGHT, entry.get("weight").getAsInt(),
                    "every entry must be weight 1, otherwise the roll is not uniform: " + entry);
            // count 1: no function, no modifier, no condition, no quality override (see class javadoc).
            assertFalse(entry.has("functions"), "entry " + i + " must not change the stack count");
            assertFalse(entry.has("modifier"), "entry " + i + " must not decorate the stack");
            assertFalse(entry.has("condition"), "entry " + i + " must be unconditional");
            assertFalse(entry.has("quality"), "quality would skew weight by luck: " + entry);
            String name = entry.get("name").getAsString();
            names.add(name);
            unique.add(name);
        }
        assertEquals(BUNDLED_SIZE, unique.size(), "no duplicate item entry (the pool is de-duplicated)");
        assertEquals(pool.items().stream().map(Identifier::toString).toList(), names,
                "entry order must equal the resolved pool order: the open roll is order-sensitive, "
                        + "so this is part of the determinism contract");
        assertEquals(SingleItemPool.bundledTokens(), names,
                "the JSON entries must be exactly the single_item_pool.txt ids (line order, one per line)");
    }

    @Test
    @DisplayName("the table key/id is fixed and names the infinity namespace")
    void tableKeyIsTheDocumentedOne() {
        assertEquals("infinity:chests/bonus_single_item", SingleItemLootTable.TABLE.identifier().toString());
        assertEquals(SingleItemLootTable.TABLE.identifier().toString(), SingleItemLootTable.TABLE_ID);
        assertEquals("minecraft:chest", SingleItemLootTable.PARAM_SET_ID);
        assertEquals(1, SingleItemLootTable.ROLLS);
        assertEquals(1, SingleItemLootTable.WEIGHT);
    }

    @Test
    @DisplayName("json() is deterministic and order sensitive; an empty/small pool keeps the same shape")
    void jsonIsDeterministicAndOrderSensitive() {
        String empty = SingleItemLootTable.json(List.of());
        assertEquals(empty, SingleItemLootTable.json(List.of()), "json() must be a pure function");
        JsonObject emptyPool = onlyPool(empty);
        assertEquals(SingleItemLootTable.ROLLS, emptyPool.get("rolls").getAsInt());
        assertEquals(0, emptyPool.getAsJsonArray("entries").size(),
                "an empty pool is a valid empty table (never produced at runtime: it disables item 4)");

        List<Identifier> small = List.of(Identifier.parse("minecraft:diamond"),
                Identifier.parse("minecraft:golden_apple"));
        String smallJson = SingleItemLootTable.json(small);
        assertEquals(smallJson, SingleItemLootTable.json(small));
        JsonArray entries = onlyPool(smallJson).getAsJsonArray("entries");
        assertEquals(2, entries.size());
        assertEquals("minecraft:diamond",
                entries.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("minecraft:golden_apple",
                entries.get(1).getAsJsonObject().get("name").getAsString());
        // The explicit pool path: de-duplicated, mod ids allowed, unknown ids dropped by the parser.
        SingleItemPool.Pool explicit = SingleItemPool.parse(
                "minecraft:diamond,minecraft:golden_apple,minecraft:diamond,infinity:fine_item",
                id -> id.toString().equals("minecraft:diamond")
                        || id.toString().equals("minecraft:golden_apple")
                        || id.toString().equals("infinity:fine_item"));
        assertEquals(3, explicit.size(), "duplicates collapse and the mod item is accepted");
        String explicitJson = SingleItemLootTable.json(explicit.items());
        assertEquals(3, onlyPool(explicitJson).getAsJsonArray("entries").size());

        // Order is part of the deterministic roll: two orderings are two different tables.
        assertNotEquals(SingleItemLootTable.json(List.of(Identifier.parse("minecraft:diamond"),
                        Identifier.parse("minecraft:golden_apple"))),
                SingleItemLootTable.json(List.of(Identifier.parse("minecraft:golden_apple"),
                        Identifier.parse("minecraft:diamond"))),
                "the entry order must be part of the JSON (a swap is a different roll)");
    }
}
