package net.jhjack.infinity.worldgen.loot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jhjack.infinity.config.TuningSupport;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootTable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure decision functions of the M40 bonus chest rework: bonus-only gating, per-biome plans,
 * chance/kind ranges, single-item share and item pick, exclusions, caches and diagnostics.
 *
 * <p>All tests run in a plain JUnit JVM: no {@code ServerLevel}, no bootstrap. The generation scope is
 * a {@link ThreadLocal} that only a real {@code applyBiomeDecoration} call can fill with a level, so
 * the tests feed {@link LootSwap#outcome}/{@link LootSwap#singleItemDecision} directly (exactly what
 * the mixin does) and assert the decision side. The dynamic loot table build
 * ({@link SingleItemLootTable#current}) needs the vanilla registries and is therefore only covered
 * through its pure JSON representation ({@link SingleItemLootTableTest}); the real mixin injection,
 * the on-open roll and the spectator message are the lead's runtime acceptance steps (report 114).
 */
class LootSwapTest {

    private static final ResourceKey<LootTable> BONUS = LootTestSupport.spawnBonusChest();

    private static final List<ResourceKey<LootTable>> STRUCTURE_CHESTS = LootTestSupport.keys(
            "minecraft:chests/village/village_toolsmith",
            "minecraft:chests/village/village_weaponsmith",
            "minecraft:chests/simple_dungeon",
            "minecraft:chests/abandoned_mineshaft",
            "minecraft:chests/bastion_treasure",
            "minecraft:chests/end_city_treasure",
            "minecraft:chests/ancient_city");

    @BeforeEach
    @AfterEach
    void clearTuningAndCache() {
        TuningSupport.clearOverrides();
        LootSwap.resetCache();
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /** Turns the item-3 swap on with explicit ranges (the test equivalent of editing the config). */
    private static void enableSwap(double chanceMin, double chanceMax, int kindsMin, int kindsMax) {
        TuningSupport.override(LootTuning.SWAP_KEY, "true");
        TuningSupport.override(LootTuning.CHANCE_MIN_KEY, Double.toString(chanceMin));
        TuningSupport.override(LootTuning.CHANCE_MAX_KEY, Double.toString(chanceMax));
        TuningSupport.override(LootTuning.KINDS_MIN_KEY, Integer.toString(kindsMin));
        TuningSupport.override(LootTuning.KINDS_MAX_KEY, Integer.toString(kindsMax));
        TuningSupport.override(LootTuning.EXCLUDE_KEY, LootTuning.DEFAULT_EXCLUDE);
        LootSwap.resetCache();
    }

    /** Turns the item-4 single-item chest on with a share and an explicit item pool. */
    private static void enableSingleItem(int share, String itemPoolCsv) {
        TuningSupport.override(LootTuning.SINGLE_ITEM_KEY, "true");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, Integer.toString(share));
        TuningSupport.override(LootTuning.SINGLE_ITEM_POOL_KEY, itemPoolCsv);
        LootSwap.resetCache();
    }

    private static LootTablePool.Pool mixedPool() {
        return LootTestSupport.pool("chests/bastion_treasure", "chests/end_city_treasure",
                "chests/ancient_city", "chests/woodland_mansion", "chests/simple_dungeon");
    }

    private static String[] biomeKeys() {
        return new String[] {
            "minecraft:plains", "minecraft:desert", "minecraft:jungle", "minecraft:taiga",
            "minecraft:swamp", "minecraft:savanna", "_generated:0", "_generated:1",
            "_generated:2", "_generated:7", "_generated:19", "minecraft:the_void"
        };
    }

    private static String biome(int index) {
        String[] keys = biomeKeys();
        return keys[index % keys.length];
    }

    /** Counts non-null table-swap decisions over {@code biomes} biomes x {@code positions} chests. */
    private static int countSwaps(LootTablePool.Pool pool, int biomes, int positions) {
        int swaps = 0;
        for (int biome = 0; biome < biomes; biome++) {
            for (int pos = 0; pos < positions; pos++) {
                if (LootSwap.outcome(1, biome(biome), pos, BONUS, pool) != null) {
                    swaps++;
                }
            }
        }
        return swaps;
    }

    private static Set<String> planTableIds(LootSwap.Plan plan) {
        Set<String> ids = new HashSet<>();
        for (ResourceKey<LootTable> table : plan.tables()) {
            ids.add(table.identifier().toString());
        }
        return ids;
    }

    private static List<String> planIds(LootSwap.Plan plan) {
        List<String> ids = new ArrayList<>();
        for (ResourceKey<LootTable> table : plan.tables()) {
            ids.add(table.identifier().toString());
        }
        return ids;
    }

    // ---------------------------------------------------------------------------------------
    // Default off / bonus chest only
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("default off: neither the bonus chest nor any structure chest changes")
    void defaultOffKeepsEveryTable() {
        assertFalse(LootSwap.swapEnabled(), "loot.chestSwap defaults to off");
        assertFalse(LootSwap.singleItemEnabled(), "loot.singleItem defaults to off");
        LootTablePool.Pool pool = mixedPool();
        for (int dim = -5; dim <= 5; dim++) {
            for (int pos = 0; pos < 32; pos++) {
                String biome = biome(pos);
                assertNull(LootSwap.outcome(dim, biome, pos, BONUS, pool),
                        "off must never replace a bonus chest (dim=" + dim + " pos=" + pos + ")");
                for (ResourceKey<LootTable> structure : STRUCTURE_CHESTS) {
                    assertNull(LootSwap.outcome(dim, biome, pos, structure, pool),
                            "off must never replace a structure chest");
                }
                assertNull(LootSwap.singleItemDecision(biome, pos, 1),
                        "off must never turn a chest into a single-item loot chest");
            }
        }
        assertEquals(0L, LootSwap.swaps(), "off must not count a single swap");
        assertEquals(0L, LootSwap.singleItems(), "off must not count a single item chest");
        assertEquals(0, LootSwap.plannedBiomes(), "off must not build a plan");
        assertTrue(LootSwap.describe().contains("chestSwap=off(default)"));
        assertTrue(LootSwap.describe().contains("singleItem=off(default)"));
    }

    @Test
    @DisplayName("only the spawn bonus chest is ever replaced; structure chests keep their table")
    void onlyBonusChestIsReplaced() {
        enableSwap(1.0, 1.0, 1, 2);
        LootTablePool.Pool pool = mixedPool();
        for (String biome : biomeKeys()) {
            for (int pos = 0; pos < 32; pos++) {
                assertNotNull(LootSwap.outcome(1, biome, pos, BONUS, pool),
                        "chance=1 must replace the bonus chest of a covered biome");
            }
        }
        // 7 structure tables x 32 positions x 12 biomes: every structure chest keeps its original table.
        int checked = 0;
        for (int biome = 0; biome < biomeKeys().length; biome++) {
            for (int pos = 0; pos < 32; pos++) {
                for (ResourceKey<LootTable> structure : STRUCTURE_CHESTS) {
                    assertNull(LootSwap.outcome(1, biome(biome), pos, structure, pool),
                            "M40: '" + structure.identifier() + "' is a structure chest, not a bonus "
                                    + "chest; it must never be swapped");
                    checked++;
                }
            }
        }
        assertEquals(STRUCTURE_CHESTS.size() * 32 * biomeKeys().length, checked);
        // Every 26.3 default pool table is likewise a structure table: still untouched as an original.
        for (ResourceKey<LootTable> structure : LootTestSupport.keys(
                LootTuning.DEFAULT_POOL.split(","))) {
            for (int pos = 0; pos < 8; pos++) {
                assertNull(LootSwap.outcome(1, "minecraft:plains", pos, structure, pool),
                        "default pool table " + structure.identifier() + " is not a bonus chest");
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Per-biome plans (M40: 逐维度 -> 逐群系)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("each biome gets its own stable plan: same biome identical, different biome independent")
    void planIsPerBiomeDeterministic() {
        enableSwap(0.2, 0.3, 1, 2);
        LootTablePool.Pool pool = mixedPool();
        LootSwap.Plan plains = LootSwap.plan("minecraft:plains", pool);
        assertEquals(plains, LootSwap.plan("minecraft:plains", pool),
                "the plan is a pure function of the biome identifier, not a live draw");
        assertEquals(1, LootSwap.plannedBiomes(), "one plan per biome, not per dimension");
        LootSwap.resetCache();
        assertEquals(plains, LootSwap.plan("minecraft:plains", pool),
                "the plan must survive a cache reset (same biome, same tables/chance)");
        LootSwap.Plan desert = LootSwap.plan("minecraft:desert", pool);
        assertNotEquals(plains, desert, "a different biome must draw its own plan");
        assertTrue(plains.replaceChance() >= 0.2 && plains.replaceChance() <= 0.3,
                "the per-biome chance must be inside chance.min..chance.max");
        assertTrue(desert.replaceChance() >= 0.2 && desert.replaceChance() <= 0.3);
        assertEquals(plains.kindCount(), plains.tables().size());
        assertEquals(plains.kindCount(), new HashSet<>(plains.tables()).size(),
                "the 1-2 kinds are distinct");
        assertEquals(2, LootSwap.plannedBiomes(), "one plan per biome, not per dimension");
    }

    @Test
    @DisplayName("biomePlanKey / biomePlanSeed are pure stable functions of the identifier")
    void biomeIdentityIsPureAndStable() {
        Identifier plains = Identifier.parse("minecraft:plains");
        Identifier generated = Identifier.parse("_generated:0");
        assertEquals("minecraft:plains", LootSwap.biomePlanKey(plains));
        assertEquals("_generated:0", LootSwap.biomePlanKey(generated));

        long seed = LootSwap.biomePlanSeed("minecraft:plains");
        assertEquals(seed, LootSwap.biomePlanSeed("minecraft:plains"),
                "no identity/hash-code dependence: the same string always gives the same seed");
        assertNotEquals(seed, LootSwap.biomePlanSeed("minecraft:desert"));
        assertNotEquals(seed, LootSwap.biomePlanSeed("_generated:0"),
                "generated random-dimension biomes are keyed like vanilla biomes");
        assertNotEquals(seed, LootSwap.biomePlanSeed("minecraft:plains "),
                "the string is hashed verbatim");
        assertNotEquals(LootSwap.stableBiomeSeed(LootSwap.KIND_SALT, "minecraft:plains"),
                LootSwap.stableBiomeSeed(LootSwap.CHANCE_SALT, "minecraft:plains"),
                "independent salts give independent draws for the same biome");
    }

    @Test
    @DisplayName("the same (biome, chest) always makes the same swap with the same deterministic seed")
    void chestDecisionIsStablePerBiomeAndPosition() {
        enableSwap(1.0, 1.0, 1, 1);
        LootTablePool.Pool pool = mixedPool();
        LootSwap.Decision first = LootSwap.outcome(7, "minecraft:plains", 123456L, BONUS, pool);
        assertNotNull(first);
        assertEquals(first, LootSwap.outcome(7, "minecraft:plains", 123456L, BONUS, pool),
                "same biome + position must make the same decision");
        assertNotEquals(0L, first.seed(), "LootTable seed 0 means 'randomize'; never emit it");
        assertEquals(LootSwap.deterministicSeed("minecraft:plains", 123456L), first.seed());
        LootSwap.resetCache();
        assertEquals(first, LootSwap.outcome(7, "minecraft:plains", 123456L, BONUS, pool),
                "the decision must survive a cache reset");
        LootSwap.Decision otherPos = LootSwap.outcome(7, "minecraft:plains", 654321L, BONUS, pool);
        assertNotEquals(first.seed(), otherPos.seed(), "different positions get different seeds");
        LootSwap.Decision otherBiome = LootSwap.outcome(7, "minecraft:desert", 123456L, BONUS, pool);
        assertNotEquals(first.seed(), otherBiome.seed(), "different biomes get different seeds");
    }

    // ---------------------------------------------------------------------------------------
    // Kind count and chance ranges
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the per-biome kind count stays in kinds.min..kinds.max, clamped to the pool size")
    void kindCountRespectsTheConfiguredBandAndThePool() {
        LootTablePool.Pool pool = mixedPool();
        enableSwap(0.5, 0.5, 2, 2);
        for (int biome = 0; biome < biomeKeys().length; biome++) {
            assertEquals(2, LootSwap.plan(biome(biome), pool).kindCount(),
                    "kinds.min=kinds.max=2 must always pick two kinds");
        }

        enableSwap(0.5, 0.5, 1, 2);
        for (int biome = 0; biome < biomeKeys().length; biome++) {
            LootSwap.Plan plan = LootSwap.plan(biome(biome), pool);
            assertTrue(plan.kindCount() >= 1 && plan.kindCount() <= 2,
                    "the default 1..2 band must never pick dozens of kinds");
        }

        enableSwap(0.5, 0.5, 3, 3);
        LootTablePool.Pool oneTable = LootTestSupport.pool("chests/bastion_treasure");
        assertEquals(1, LootSwap.plan("minecraft:plains", oneTable).kindCount(),
                "kindCount is clamped to the pool size");
    }

    @Test
    @DisplayName("chance=0 never replaces, chance=1 replaces every bonus chest")
    void probabilityBoundaries() {
        LootTablePool.Pool pool = mixedPool();
        enableSwap(0.0, 0.0, 1, 2);
        assertEquals(0, countSwaps(pool, 32, 32),
                "a biome with chance=0 must keep its bonus chest");

        enableSwap(1.0, 1.0, 1, 2);
        assertEquals(32 * 32, countSwaps(pool, 32, 32),
                "a biome with chance=1 must replace every bonus chest");
        assertEquals(32L * 32L, LootSwap.swaps());
    }

    @Test
    @DisplayName("the default 0.05..0.25 band replaces only a small share of the bonus chests")
    void defaultChanceIsASmallShare() {
        LootTablePool.Pool pool = mixedPool();
        enableSwap(LootTuning.DEFAULT_CHANCE_MIN, LootTuning.DEFAULT_CHANCE_MAX, 1, 2);
        int swapped = countSwaps(pool, 64, 64);
        int total = 64 * 64;
        assertTrue(swapped > 0, "the default band must still do something");
        assertTrue(swapped < total / 2,
                "chance <= 0.25: at most a quarter of the chests may be replaced, got " + swapped);
        for (int biome = 0; biome < 64; biome++) {
            LootSwap.Plan plan = LootSwap.plan(biome(biome), pool);
            assertTrue(plan.replaceChance() >= LootTuning.DEFAULT_CHANCE_MIN
                    && plan.replaceChance() <= LootTuning.DEFAULT_CHANCE_MAX);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Exclusions
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("loot.chestExclude never becomes a target and can turn the whole swap off")
    void excludedTablesAreNeverUsedOrReplaced() {
        enableSwap(1.0, 1.0, 1, 2);
        // (a) an excluded target table leaves the drawing pool, so it is never chosen for any biome.
        LootTablePool.Pool excluding = LootTablePool.parse(
                LootTestSupport.csv("minecraft:chests/bastion_treasure",
                        "minecraft:chests/desert_pyramid"),
                LootTestSupport.csv("minecraft:chests/desert_pyramid"),
                key -> true);
        assertEquals(1, excluding.tables().size());
        assertTrue(excluding.excluded(LootTestSupport.key("chests/desert_pyramid")));
        for (int biome = 0; biome < biomeKeys().length; biome++) {
            LootSwap.Plan plan = LootSwap.plan(biome(biome), excluding);
            assertFalse(planTableIds(plan).contains("minecraft:chests/desert_pyramid"),
                    "the excluded table must never be drawn as a replacement kind");
        }

        // (b) listing the bonus chest itself in loot.chestExclude is the config-level off switch.
        TuningSupport.override(LootTuning.EXCLUDE_KEY, "minecraft:chests/spawn_bonus_chest");
        LootSwap.resetCache();
        LootTablePool.Pool offSwitch = LootTablePool.parse(LootTuning.DEFAULT_POOL,
                LootTuning.excludeText(), key -> true);
        assertTrue(offSwitch.excluded(BONUS));
        for (int pos = 0; pos < 32; pos++) {
            assertNull(LootSwap.outcome(1, "minecraft:plains", pos, BONUS, offSwitch),
                    "excluding the bonus chest original disables the swap");
        }
        assertEquals(0L, LootSwap.swaps());
    }

    // ---------------------------------------------------------------------------------------
    // Single-item chests (M40 item 4)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the single-item share is a deterministic per-biome 0/500/1000 permille draw")
    void singleItemShareIsDeterministic() {
        enableSingleItem(0, "minecraft:stone,minecraft:diamond");
        for (int biome = 0; biome < 64; biome++) {
            assertFalse(LootSwap.singleItemBiome(biome(biome)), "share=0 must never hit");
            assertNull(LootSwap.singleItemDecision(biome(biome), biome, 2),
                    "share=0 must never produce a single-item chest decision");
        }

        enableSingleItem(1000, "minecraft:stone,minecraft:diamond");
        for (int biome = 0; biome < 64; biome++) {
            assertTrue(LootSwap.singleItemBiome(biome(biome)), "share=1000 must hit every biome");
            assertNotNull(LootSwap.singleItemDecision(biome(biome), biome, 2),
                    "share=1000 must turn every bonus chest into a single-item loot chest");
        }

        enableSingleItem(500, "minecraft:stone,minecraft:diamond");
        int hits = 0;
        for (int biome = 0; biome < 256; biome++) {
            String key = String.format("_generated:%d", biome);
            boolean first = LootSwap.singleItemBiome(key);
            if (first) {
                hits++;
            }
            assertEquals(first, LootSwap.singleItemBiome(key),
                    "the share decision must be stable for the same biome");
        }
        assertTrue(hits > 64 && hits < 192,
                "share=500 must hit roughly half of the biomes, got " + hits + "/256");

        enableSingleItem(500, "minecraft:stone,minecraft:diamond");
        boolean before = LootSwap.singleItemBiome("minecraft:plains");
        LootSwap.resetCache();
        assertEquals(before, LootSwap.singleItemBiome("minecraft:plains"),
                "the share survives a cache reset");
    }

    @Test
    @DisplayName("a hit returns the dynamic table key + a deterministic seed; pool size gates the hit")
    void singleItemDecisionIsDeterministic() {
        enableSingleItem(1000, "minecraft:diamond,minecraft:golden_apple,minecraft:elytra");
        LootSwap.SingleItemDecision first = LootSwap.singleItemDecision("minecraft:plains",
                123456L, 3);
        assertNotNull(first, "share=1000 and a usable pool must produce a decision");
        assertEquals(SingleItemLootTable.TABLE, first.table(),
                "M42-A: the chest carries the dynamic single-item loot table, not a pre-filled item");
        assertEquals("infinity:chests/bonus_single_item", first.table().identifier().toString());
        assertEquals(LootSwap.deterministicSeed("minecraft:plains", 123456L), first.seed(),
                "the seed must be the deterministic per-(biome, position) seed");
        assertNotEquals(0L, first.seed(),
                "LootTable seed 0 means 'randomize'; never emit it, or the open roll stops being stable");
        assertEquals(0L, LootSwap.singleItems(),
                "a pure decision must not count a chest (the mixin counts it only after it attached "
                        + "the table + seed)");
        assertEquals(first, LootSwap.singleItemDecision("minecraft:plains", 123456L, 3),
                "same biome + position + pool size must make the same decision");
        LootSwap.resetCache();
        TuningSupport.override(LootTuning.SINGLE_ITEM_KEY, "true");
        TuningSupport.override(LootTuning.SINGLE_ITEM_SHARE_KEY, "1000");
        TuningSupport.override(LootTuning.SINGLE_ITEM_POOL_KEY, "minecraft:diamond,"
                + "minecraft:golden_apple,minecraft:elytra");
        assertEquals(first, LootSwap.singleItemDecision("minecraft:plains", 123456L, 3),
                "the decision must survive a cache reset (deterministic across restarts)");
        assertEquals(0L, LootSwap.singleItems(), "still no chest was written");
        LootSwap.noteSingleItem();
        assertEquals(1L, LootSwap.singleItems(),
                "the mixin counts a chest after it attached the table + seed");

        LootSwap.SingleItemDecision otherPos =
                LootSwap.singleItemDecision("minecraft:plains", 654321L, 3);
        assertNotNull(otherPos);
        assertNotEquals(first.seed(), otherPos.seed(), "different positions get different seeds");
        LootSwap.SingleItemDecision otherBiome =
                LootSwap.singleItemDecision("minecraft:desert", 123456L, 3);
        assertNotNull(otherBiome);
        assertNotEquals(first.seed(), otherBiome.seed(), "different biomes get different seeds");
        assertEquals(first.table(), otherPos.table(),
                "every single-item chest uses the same dynamic table key; only the seed differs");

        // The usable pool gates the decision: an empty pool keeps the chest a normal loot chest.
        assertNull(LootSwap.singleItemDecision("minecraft:plains", 123456L, 0),
                "an empty item pool must not turn the chest into a single-item loot chest");
        assertNull(LootSwap.singleItemDecision(null, 123456L, 3),
                "an unkeyed biome cannot be deterministic");
        assertEquals(1L, LootSwap.singleItems(),
                "decisions alone never bump the counter: only noteSingleItem() does");
    }

    @Test
    @DisplayName("item 3 and item 4 are independent: a missed biome still swaps its table")
    void singleItemAndSwapAreIndependent() {
        enableSwap(1.0, 1.0, 1, 2);
        enableSingleItem(1000, "minecraft:diamond");
        LootTablePool.Pool tablePool = mixedPool();
        for (int pos = 0; pos < 16; pos++) {
            assertNotNull(LootSwap.singleItemDecision("minecraft:plains", pos, 1));
            assertNotNull(LootSwap.outcome(1, "minecraft:plains", pos, BONUS, tablePool),
                    "the two decision functions are independent; the mixin prefers the single item");
        }

        enableSwap(1.0, 1.0, 1, 2);
        enableSingleItem(0, "minecraft:diamond");
        for (int pos = 0; pos < 16; pos++) {
            assertNull(LootSwap.singleItemDecision("minecraft:plains", pos, 1),
                    "share=0 means no single-item biome");
            assertNotNull(LootSwap.outcome(1, "minecraft:plains", pos, BONUS, tablePool),
                    "a non-single-item biome still gets the item-3 table swap");
        }
    }

    // ---------------------------------------------------------------------------------------
    // Caches, diagnostics, counters
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("the pool and plan caches are stable and reset only on request")
    void cachesAreIdempotent() {
        enableSwap(0.5, 0.5, 1, 2);
        LootTablePool.Pool first = LootSwap.pool();
        assertSame(first, LootSwap.pool(), "the pool is parsed once");
        assertFalse(first.isEmpty());
        LootSwap.Plan plan = LootSwap.plan("minecraft:plains", first);
        assertSame(plan, LootSwap.plan("minecraft:plains", first), "the plan is cached per biome");
        assertEquals(1, LootSwap.plannedBiomes());
        LootSwap.resetCache();
        assertEquals(0, LootSwap.plannedBiomes());
        assertEquals(0L, LootSwap.swaps());
        assertEquals(plan, LootSwap.plan("minecraft:plains", LootSwap.pool()),
                "the rebuilt plan is identical");
    }

    @Test
    @DisplayName("describe() is one line and names the bonus-only semantics and both switches")
    void describeIsOneLine() {
        String off = LootSwap.describe();
        assertFalse(off.contains("\n"), "the /infinity perf line must be a single line");
        assertTrue(off.contains("chestSwap=off(default)"));
        assertTrue(off.contains("bonusOnly=minecraft:chests/spawn_bonus_chest"),
                "the bonus-only semantics must be visible in the perf line");
        assertTrue(off.contains("chance=0.050..0.250"));
        assertTrue(off.contains("kinds=1..2"));
        assertTrue(off.contains("singleItem=off(default)"));
        assertTrue(off.contains("share=500/1000"));
        assertTrue(off.contains("singleItemTable=infinity:chests/bonus_single_item"),
                "M42-A: the perf line names the dynamic single-item loot table key");
        assertTrue(off.contains("biomePlans=0"));
        assertTrue(off.contains("genScopes=0"));

        enableSwap(0.5, 0.5, 1, 2);
        enableSingleItem(500, "minecraft:diamond,minecraft:apple");
        String on = LootSwap.describe();
        assertTrue(on.contains("chestSwap=on"));
        assertTrue(on.contains("singleItem=on"));
        assertTrue(on.contains("pool=33 ids"), "an enabled describe resolves the loot pool size");
        assertTrue(on.contains("singleItemPool="), "an enabled describe resolves the item pool");
        assertFalse(on.contains("singleItemPool=(not resolved)"));
    }

    @Test
    @DisplayName("the generation-scope and bonus-chest counters are off-gated and observable")
    void generationCountersAreOffGated() {
        assertEquals(0L, scopes(), "the default describe line reports zero generation scopes");

        LootSwap.enterGeneration(null);
        assertEquals(0L, scopes(), "off: enterGeneration must not count a scope");

        enableSwap(0.5, 0.5, 1, 2);
        LootSwap.enterGeneration(null);
        assertEquals(1L, scopes(), "on: the scope entry is counted (null level cannot be stored)");
        assertNull(LootSwap.generationScope(), "a null WorldGenLevel must not open a scope");
        LootSwap.exitGeneration(null);

        LootSwap.noteBonusChest();
        assertEquals(1L, LootSwap.bonusChests(), "the bonus-chest diagnostic counter works");
    }

    private static long scopes() {
        String line = LootSwap.describe();
        int index = line.indexOf("genScopes=");
        assertTrue(index >= 0);
        return Long.parseLong(line.substring(index + "genScopes=".length()).trim());
    }

    // ---------------------------------------------------------------------------------------
    // Per-biome table content (the user-visible promise)
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("every biome's swapped chest only ever becomes one of that biome's 1-2 tables")
    void swappedChestOnlyUsesTheBiomeTables() {
        enableSwap(1.0, 1.0, 1, 2);
        LootTablePool.Pool pool = mixedPool();
        for (int biome = 0; biome < biomeKeys().length; biome++) {
            String key = biome(biome);
            LootSwap.Plan plan = LootSwap.plan(key, pool);
            Set<String> allowed = planTableIds(plan);
            assertEquals(plan.kindCount(), allowed.size());
            for (int pos = 0; pos < 32; pos++) {
                LootSwap.Decision decision = LootSwap.outcome(1, key, pos, BONUS, pool);
                assertNotNull(decision);
                assertTrue(allowed.contains(decision.table().identifier().toString()),
                        "chest of biome " + key + " got " + decision.table().identifier()
                                + " which is not one of " + planIds(plan));
            }
        }
    }
}
