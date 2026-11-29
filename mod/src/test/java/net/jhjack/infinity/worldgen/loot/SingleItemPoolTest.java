package net.jhjack.infinity.worldgen.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link SingleItemPool}: the bundled 26.3 survival-obtainable pool and the config parser.
 *
 * <p>The bundled resource is checked as a contract: it must be packaged, non-empty, carry no
 * technical/creative id and have no duplicates. It is the entry list of the M42-A dynamic single-item
 * loot table ({@link SingleItemLootTable}), so the shape assertions live in
 * {@link SingleItemLootTableTest} and this class covers the id space only. The Java side is the same
 * generator output ({@code mod/tools/gen_single_item_pool.py --check} verifies the file is up to date).
 */
class SingleItemPoolTest {

    /**
     * 26.3 item count derived by the generator; kept in sync by {@code --check}. The M40 wave-1 audit
     * M1 fix reduced the pool to 1513: {@code petrified_oak_slab}, {@code player_head} and
     * {@code dragon_head} have only their own block loot table and no 26.3 creation path (audit
     * report 106 §4.3 M1 + the generator's data-driven self-drop rule), so they are excluded.
     */
    private static final int BUNDLED_SIZE = 1513;

    @Test
    @DisplayName("the bundled default pool is packaged, complete and free of technical/creative ids")
    void bundledPoolIsClean() {
        List<String> tokens = SingleItemPool.bundledTokens();
        assertEquals(BUNDLED_SIZE, tokens.size(),
                "the bundled pool must contain the 26.3 survival-obtainable ids; regenerate with "
                        + "mod/tools/gen_single_item_pool.py when the game version changes");
        SingleItemPool.Pool pool = LootTestSupport.bundledItemPool();
        assertTrue(pool.bundled(), "the sentinel must resolve to the bundled pool");
        assertEquals(BUNDLED_SIZE, pool.size());
        assertTrue(pool.dropped().isEmpty(), "no bundled id may be malformed: " + pool.dropped());
        Set<String> ids = new java.util.HashSet<>();
        pool.items().forEach(id -> ids.add(id.toString()));
        assertEquals(pool.size(), ids.size(), "the bundled pool must have no duplicates");
        pool.items().forEach(id -> assertEquals("minecraft", id.getNamespace(),
                "the bundled pool is vanilla 26.3: " + id));

        // A player must be able to use what the chest hands out: no creative/technical/command items.
        for (String banned : new String[]{
                "minecraft:air", "minecraft:barrier", "minecraft:bedrock",
                "minecraft:command_block", "minecraft:chain_command_block",
                "minecraft:repeating_command_block", "minecraft:command_block_minecart",
                "minecraft:structure_block", "minecraft:structure_void", "minecraft:jigsaw",
                "minecraft:barrier", "minecraft:light", "minecraft:debug_stick",
                "minecraft:knowledge_book", "minecraft:spawner", "minecraft:trial_spawner",
                "minecraft:vault", "minecraft:reinforced_deepslate", "minecraft:budding_amethyst",
                "minecraft:infested_stone", "minecraft:infested_deepslate",
                "minecraft:end_portal_frame", "minecraft:farmland", "minecraft:dirt_path",
                "minecraft:filled_map", "minecraft:woodland_mansion_map",
                "minecraft:flow_pottery_sherd",
                // M40 wave-1 audit M1 class: only its own block loot table, no creation path in 26.3.
                "minecraft:petrified_oak_slab", "minecraft:player_head", "minecraft:dragon_head"}) {
            assertFalse(ids.contains(banned),
                    "technical/creative/unobtainable id must not be in the single-item pool: " + banned);
        }
        for (String id : ids) {
            assertFalse(id.endsWith("_spawn_egg"),
                    "spawn eggs are creative-only and must not be in the pool: " + id);
        }

        // The fun/valuable survival items the user can actually be surprised by are present.
        for (String wanted : new String[]{
                "minecraft:diamond", "minecraft:golden_apple", "minecraft:elytra",
                "minecraft:nether_star", "minecraft:enchanted_golden_apple",
                "minecraft:enchanted_book", "minecraft:music_disc_otherside",
                "minecraft:ancient_debris", "minecraft:dragon_breath",
                "minecraft:axolotl_bucket", "minecraft:map"}) {
            assertTrue(ids.contains(wanted), "the survival pool must contain " + wanted);
        }
    }

    @Test
    @DisplayName("the default sentinel is case-insensitive and ignores the config whitespace")
    void sentinelIsAccepted() {
        assertEquals(SingleItemPool.DEFAULT_SENTINEL, LootTuning.DEFAULT_SINGLE_ITEM_POOL);
        for (String sentinel : new String[]{SingleItemPool.DEFAULT_SENTINEL, "DEFAULT", " default "}) {
            SingleItemPool.Pool pool = SingleItemPool.parse(sentinel, id -> true);
            assertTrue(pool.bundled(), "'" + sentinel + "' must mean the bundled pool");
            assertEquals(BUNDLED_SIZE, pool.size());
        }
        // An empty value falls back to the bundled default, like every other TuningSupport text key.
        assertTrue(SingleItemPool.parse("", id -> true).bundled());
        assertTrue(SingleItemPool.parse(null, id -> true).bundled());
    }

    @Test
    @DisplayName("an explicit list is normalized, de-duplicated and configurable")
    void explicitListIsParsedAndNormalized() {
        SingleItemPool.Pool pool = SingleItemPool.parse(
                "minecraft:diamond, golden_apple ,Minecraft:no_such_item,minecraft:diamond",
                id -> id.toString().equals("minecraft:golden_apple"));
        assertFalse(pool.bundled(), "an explicit list is not the bundled pool");
        assertEquals(1, pool.size(), "only the id the existence predicate accepts stays");
        assertEquals("minecraft:golden_apple", pool.items().get(0).toString());
        assertTrue(pool.dropped().size() >= 1, "unknown ids are reported as dropped");
    }

    @Test
    @DisplayName("the parser splits on commas and newlines, like the bundled file and the config")
    void commasAndWhitespaceAreAccepted() {
        SingleItemPool.Pool pool = SingleItemPool.parse(
                "minecraft:diamond,minecraft:apple\nminecraft:stick\n\n"
                        + "minecraft:emerald, minecraft:gold_ingot",
                id -> true);
        assertEquals(Set.of("minecraft:diamond", "minecraft:apple", "minecraft:stick",
                "minecraft:emerald", "minecraft:gold_ingot"),
                new java.util.HashSet<>(pool.items().stream().map(Identifier::toString).toList()));
        assertEquals(5, pool.size());
        assertTrue(pool.dropped().isEmpty());

        // The bundled file is line based and may carry '#' provenance header lines; bundledTokens()
        // must skip them before they ever reach the parser (see bundledPoolIsClean).
        assertTrue(SingleItemPool.bundledTokens().stream().noneMatch(token -> token.startsWith("#")),
                "bundled comment lines are not pool entries");
    }

    @Test
    @DisplayName("malformed ids are skipped with a WARN, never thrown")
    void malformedIdsAreSkipped() {
        SingleItemPool.Pool pool = SingleItemPool.parse(
                "minecraft:diamond,:::,Minecraft:diamond",
                id -> true);
        assertEquals(1, pool.size());
        assertEquals(2, pool.dropped().size(), "two malformed tokens were dropped: " + pool.dropped());
        assertNull(SingleItemPool.parseId(":::"));
        assertNull(SingleItemPool.parseId(""));
        assertNull(SingleItemPool.parseId("Minecraft:diamond"),
                "a namespace with upper case letters is not a valid resource location");
        assertNotNull(SingleItemPool.parseId("diamond"));
        assertEquals("minecraft:diamond", SingleItemPool.parseId("diamond").toString());
    }

    @Test
    @DisplayName("minecraft:air is always dropped: the item codec refuses it as a loot entry")
    void airIsNeverAPoolEntry() {
        // Item#CODEC validates "Item must not be minecraft:air" (26.3 Item.java:113-115), so a single
        // air entry would make the whole dynamic M42-A loot table undecodable.
        SingleItemPool.Pool pool = SingleItemPool.parse("minecraft:air,minecraft:diamond", id -> true);
        assertEquals(1, pool.size(), "air must be dropped even though the item registry knows it");
        assertEquals("minecraft:diamond", pool.items().get(0).toString());
        assertEquals(1, pool.dropped().size());
        assertEquals("minecraft:air", pool.dropped().get(0),
                "the drop must be reported so a user config can be fixed");
    }

    @Test
    @DisplayName("an empty pool is empty and never throws; unknown pool ids are dropped")
    void emptyPoolIsSafe() {
        SingleItemPool.Pool empty = SingleItemPool.parseTokens(List.of(), id -> true, false);
        assertTrue(empty.isEmpty());
        SingleItemPool.Pool noKnown = SingleItemPool.parse("minecraft:diamond,minecraft:apple",
                id -> false);
        assertTrue(noKnown.isEmpty(), "a pool whose ids do not exist in this version is empty");
        assertEquals(2, noKnown.dropped().size());
    }
}
