package net.jhjack.infinity.worldgen.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link LootTablePool}: pool parsing, 26.3 id validation, {@code chests/} filter, M40 exclusion
 * semantics.
 *
 * <p>The runtime path validates against {@code BuiltInLootTables#all()} (the 26.3 built-in chest
 * tables); the tests use a fake existence set so the skip behaviour is pinable, plus one test of the
 * real default pool against the real built-in set.
 */
class LootTablePoolTest {

    /** A fake "these loot tables exist" set. */
    private static Set<ResourceKey<LootTable>> existing(String... ids) {
        Set<ResourceKey<LootTable>> set = new HashSet<>();
        for (String id : ids) {
            set.add(LootTestSupport.key(id));
        }
        return set;
    }

    @Test
    @DisplayName("the default pool is 33 real 26.3 built-in chest tables, drops nothing and excludes nothing")
    void defaultPoolIsFullyValid() {
        LootTablePool.Pool pool = LootTablePool.parse(LootTuning.DEFAULT_POOL,
                LootTuning.DEFAULT_EXCLUDE);
        assertFalse(pool.isEmpty(), "the default pool must resolve to usable tables");
        assertTrue(pool.dropped().isEmpty(),
                "no default id may be missing in 26.3; dropped=" + pool.dropped());
        assertEquals(33, pool.tables().size());
        assertTrue(pool.excluded().isEmpty(),
                "M40: the default exclusion list is empty (the M39 built-in bonus-chest exclusion is "
                        + "gone, it made the requested replacement impossible)");
        assertTrue(LootTablePool.isBuiltIn(LootTestSupport.key("minecraft:chests/bastion_treasure")));
        assertTrue(LootTablePool.isBuiltIn(LootTestSupport.key("minecraft:chests/spawn_bonus_chest")));
    }

    @Test
    @DisplayName("an id that does not exist in 26.3 is skipped with a WARN, never used")
    void unknownIdsAreSkipped() {
        Set<ResourceKey<LootTable>> exists = existing("minecraft:chests/simple_dungeon");
        LootTablePool.Pool pool = LootTablePool.parse(
                LootTestSupport.csv("minecraft:chests/simple_dungeon",
                        "minecraft:chests/does_not_exist_in_26_3"),
                "", key -> exists.contains(key));
        assertEquals(1, pool.tables().size());
        assertEquals(LootTestSupport.key("minecraft:chests/simple_dungeon"), pool.tables().get(0));
        assertEquals(List.of("minecraft:chests/does_not_exist_in_26_3"), pool.dropped());
    }

    @Test
    @DisplayName("only chests/ loot tables are accepted: a chest cannot be filled with another param set")
    void nonChestTablesAreSkipped() {
        LootTablePool.Pool pool = LootTablePool.parse(
                LootTestSupport.csv("minecraft:chests/simple_dungeon", "minecraft:blocks/stone"),
                "", key -> true);
        assertEquals(1, pool.tables().size());
        assertEquals(1, pool.dropped().size());
        assertTrue(pool.dropped().get(0).contains("blocks/stone"));
    }

    @Test
    @DisplayName("a malformed id token is skipped, not thrown")
    void malformedIdsAreSkipped() {
        LootTablePool.Pool pool = LootTablePool.parse("chests/simple_dungeon,cHeSts with spaces",
                "", key -> true);
        assertEquals(1, pool.tables().size());
        assertEquals(1, pool.dropped().size());
    }

    @Test
    @DisplayName("M40: excluded ids leave the drawing pool and stay in the exclusion set")
    void excludedIdsLeaveThePool() {
        Set<ResourceKey<LootTable>> exists = existing(
                "minecraft:chests/simple_dungeon", "minecraft:chests/bastion_treasure",
                "minecraft:chests/desert_pyramid");
        LootTablePool.Pool pool = LootTablePool.parse(
                LootTestSupport.csv("minecraft:chests/simple_dungeon",
                        "minecraft:chests/bastion_treasure"),
                LootTestSupport.csv("minecraft:chests/simple_dungeon"),
                key -> exists.contains(key));
        assertEquals(1, pool.tables().size());
        assertEquals(LootTestSupport.key("minecraft:chests/bastion_treasure"),
                pool.tables().get(0),
                "the excluded id must never be used as a replacement target");
        assertTrue(pool.excluded(LootTestSupport.key("minecraft:chests/simple_dungeon")));
        assertFalse(pool.excluded(LootTestSupport.spawnBonusChest()),
                "the spawn bonus chest is not excluded unless the config says so");
    }

    @Test
    @DisplayName("M40: listing the spawn bonus chest in loot.chestExclude is the config-level off switch")
    void excludingTheBonusChestDisablesTheSwap() {
        LootTablePool.Pool pool = LootTablePool.parse(LootTuning.DEFAULT_POOL,
                LootTestSupport.csv("minecraft:chests/spawn_bonus_chest"), key -> true);
        assertTrue(pool.excluded(LootTestSupport.spawnBonusChest()),
                "the decision function must see the bonus chest as excluded");
        assertFalse(pool.isEmpty(), "the target pool itself is unaffected");
        assertFalse(pool.tables().contains(LootTestSupport.spawnBonusChest()),
                "the bonus chest is not a replacement target either");
    }

    @Test
    @DisplayName("ids without a namespace are read as minecraft:, and duplicates collapse")
    void idsAreNormalizedAndDeduplicated() {
        LootTablePool.Pool pool = LootTablePool.parse(
                "chests/simple_dungeon,minecraft:chests/simple_dungeon,chests/simple_dungeon",
                "", key -> true);
        assertEquals(1, pool.tables().size());
        assertEquals(LootTestSupport.key("chests/simple_dungeon"), pool.tables().get(0));
    }

    @Test
    @DisplayName("an empty or fully-invalid pool resolves to an empty pool, never to an exception")
    void emptyPoolIsEmpty() {
        LootTablePool.Pool empty = LootTablePool.parse("", "", key -> true);
        assertTrue(empty.isEmpty());
        assertTrue(empty.excluded().isEmpty());
        LootTablePool.Pool allInvalid = LootTablePool.parse(
                "minecraft:chests/does_not_exist", "", key -> false);
        assertTrue(allInvalid.isEmpty());
        assertEquals(1, allInvalid.dropped().size());
    }

    @Test
    @DisplayName("a single id can be parsed for diagnostics")
    void singleIdParsing() {
        assertNull(LootTablePool.parseId("", true, key -> true, null, "test"));
        ResourceKey<LootTable> key = LootTablePool.parseId("chests/bastion_treasure", true,
                k -> true, null, "test");
        assertEquals(ResourceKey.create(Registries.LOOT_TABLE,
                        Identifier.parse("minecraft:chests/bastion_treasure")),
                key);
        assertEquals(LootTestSupport.key("chests/bastion_treasure"),
                LootTablePool.parseId("minecraft:chests/bastion_treasure", true, k -> true,
                        null, "test"));
        assertNull(LootTablePool.parseId("chests/unknown", true, k -> false, null, "test"));
    }
}
