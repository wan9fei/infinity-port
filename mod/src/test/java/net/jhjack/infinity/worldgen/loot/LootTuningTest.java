package net.jhjack.infinity.worldgen.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.jhjack.infinity.config.TuningSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The {@code loot.*} tuning keys: default-off switches, documented defaults, overrides and range
 * repair/clamp of the M39 + M40 keys.
 *
 * <p>Every key is registered through {@link TuningSupport#define}, so a renamed key fails here instead
 * of silently doing nothing in a live server. {@link TuningSupport#override} /
 * {@link TuningSupport#clearOverrides} keep the test independent of the dev JVM's config directory.
 */
class LootTuningTest {

    @BeforeEach
    @AfterEach
    void clearTuningOverrides() {
        TuningSupport.clearOverrides();
        LootSwap.resetCache();
    }

    @Test
    @DisplayName("both master switches are off by default (the user's default-off requirement)")
    void bothSwitchesAreOffByDefault() {
        assertFalse(LootTuning.swapEnabled(),
                "loot.chestSwap must default to false: off = byte-for-byte vanilla chests");
        assertFalse(LootTuning.DEFAULT_SWAP);
        assertFalse(LootTuning.singleItemEnabled(),
                "loot.singleItem must default to false: item 4 is opt-in");
        assertFalse(LootTuning.DEFAULT_SINGLE_ITEM);
        assertFalse(LootSwap.featureEnabled(), "both off means the generation scope is not even opened");
    }

    @Test
    @DisplayName("the documented defaults of every loot.* key")
    void theDefaultsAreTheDocumentedOnes() {
        assertEquals(0.05, LootTuning.chanceRange()[0], 1.0e-9);
        assertEquals(0.25, LootTuning.chanceRange()[1], 1.0e-9);
        assertEquals(1, LootTuning.kindsRange()[0]);
        assertEquals(2, LootTuning.kindsRange()[1]);
        assertEquals(LootTuning.DEFAULT_POOL, LootTuning.poolText());
        assertEquals("", LootTuning.excludeText());
        assertEquals(500, LootTuning.singleItemSharePermille(),
                "the default single-item share is half of the biomes (500 permille)");
        assertEquals(500, LootTuning.DEFAULT_SINGLE_ITEM_SHARE);
        assertEquals(SingleItemPool.DEFAULT_SENTINEL, LootTuning.singleItemPoolText(),
                "the pool default is the bundled survival-obtainable pool sentinel");
        assertEquals(SingleItemPool.DEFAULT_SENTINEL, LootTuning.DEFAULT_SINGLE_ITEM_POOL);

        // M40 removed the M39 built-in exclusion: the bonus chest is now the only chest that *can* be
        // replaced, so an empty exclude list must leave it fully replaceable.
        assertTrue(LootTuning.DEFAULT_EXCLUDE.isEmpty());
        LootTablePool.Pool pool = LootTablePool.parse(LootTuning.DEFAULT_POOL,
                LootTuning.DEFAULT_EXCLUDE);
        assertFalse(pool.excluded(LootTestSupport.spawnBonusChest()),
                "no built-in exclusion of the bonus chest any more (that was the M39 user bug)");

        // The user named these tables explicitly in M39; they must stay part of the default pool.
        for (String required : new String[]{
                "minecraft:chests/bastion_treasure",
                "minecraft:chests/end_city_treasure",
                "minecraft:chests/stronghold_library",
                "minecraft:chests/stronghold_crossing",
                "minecraft:chests/stronghold_corridor",
                "minecraft:chests/woodland_mansion",
                "minecraft:chests/ancient_city"}) {
            assertTrue(LootTuning.DEFAULT_POOL.contains(required),
                    "the default pool must contain " + required);
        }
    }

    @Test
    @DisplayName("every loot.* key can be overridden with a non-default value")
    void everyKeyCanBeOverridden() {
        TuningSupport.override(LootTuning.SWAP_KEY, "true");
        TuningSupport.override(LootTuning.CHANCE_MIN_KEY, "0.6");
        TuningSupport.override(LootTuning.CHANCE_MAX_KEY, "0.9");
        TuningSupport.override(LootTuning.KINDS_MIN_KEY, "3");
        TuningSupport.override(LootTuning.KINDS_MAX_KEY, "4");
        TuningSupport.override(LootTuning.POOL_KEY, "chests/simple_dungeon,chests/bastion_treasure");
        TuningSupport.override(LootTuning.EXCLUDE_KEY, "chests/desert_pyramid");
        TuningSupport.override(LootTuning.SINGLE_ITEM_KEY, "true");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "250");
        TuningSupport.override(LootTuning.SINGLE_ITEM_POOL_KEY, "minecraft:diamond,minecraft:apple");

        assertTrue(LootTuning.swapEnabled());
        assertTrue(LootTuning.singleItemEnabled());
        assertTrue(LootSwap.featureEnabled());
        double[] chance = LootTuning.chanceRange();
        assertEquals(0.6, chance[0], 1.0e-9);
        assertEquals(0.9, chance[1], 1.0e-9);
        int[] kinds = LootTuning.kindsRange();
        assertEquals(3, kinds[0]);
        assertEquals(4, kinds[1]);
        assertEquals("chests/simple_dungeon,chests/bastion_treasure", LootTuning.poolText());
        assertEquals("chests/desert_pyramid", LootTuning.excludeText());
        assertEquals(250, LootTuning.singleItemSharePermille());
        assertEquals("minecraft:diamond,minecraft:apple", LootTuning.singleItemPoolText());
    }

    @Test
    @DisplayName("min > max is repaired to min <= max, like every other M39 range pair")
    void invertedRangesAreRepaired() {
        TuningSupport.override(LootTuning.CHANCE_MIN_KEY, "0.8");
        TuningSupport.override(LootTuning.CHANCE_MAX_KEY, "0.2");
        double[] chance = LootTuning.chanceRange();
        assertEquals(0.2, chance[0], 1.0e-9, "the inverted band must be swapped, not emptied");
        assertEquals(0.8, chance[1], 1.0e-9);

        TuningSupport.override(LootTuning.KINDS_MIN_KEY, "5");
        TuningSupport.override(LootTuning.KINDS_MAX_KEY, "1");
        int[] kinds = LootTuning.kindsRange();
        assertEquals(1, kinds[0], "the inverted band must be swapped, not emptied");
        assertEquals(5, kinds[1]);
    }

    @Test
    @DisplayName("out-of-range values are clamped to the documented bounds")
    void outOfRangeValuesAreClamped() {
        TuningSupport.override(LootTuning.CHANCE_MIN_KEY, "-3.0");
        TuningSupport.override(LootTuning.CHANCE_MAX_KEY, "7.0");
        double[] chance = LootTuning.chanceRange();
        assertEquals(0.0, chance[0], 1.0e-9);
        assertEquals(1.0, chance[1], 1.0e-9);

        TuningSupport.override(LootTuning.KINDS_MIN_KEY, "0");
        TuningSupport.override(LootTuning.KINDS_MAX_KEY, "999");
        int[] kinds = LootTuning.kindsRange();
        assertEquals(1, kinds[0], "at least one kind");
        assertEquals(64, kinds[1], "the upper clamp matches the other M39 count ranges");
    }

    @Test
    @DisplayName("the single-item share is clamped to 0..1000 permille (fix for min>max/out-of-range)")
    void singleItemShareIsClamped() {
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "1500");
        assertEquals(1000, LootTuning.singleItemSharePermille(),
                "1500 permille must clamp to 1000 (every biome), never to a weird value");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "-7");
        assertEquals(0, LootTuning.singleItemSharePermille(), "a negative share clamps to 0");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "not-a-number");
        assertEquals(LootTuning.DEFAULT_SINGLE_ITEM_SHARE, LootTuning.singleItemSharePermille(),
                "garbage falls back to the documented default 500");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "0");
        assertEquals(0, LootTuning.singleItemSharePermille());
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "1000");
        assertEquals(1000, LootTuning.singleItemSharePermille());
    }
}
