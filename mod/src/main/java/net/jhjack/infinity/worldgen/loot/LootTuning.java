package net.jhjack.infinity.worldgen.loot;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The {@code loot.*} tuning keys of the random-dimension <b>bonus chest</b> loot rework (M40 item 3/4,
 * owner: loot-dev).
 *
 * <h2>What the feature does (M40 semantics)</h2>
 * A random {@code infinity:dim_<id>} dimension places its spawn bonus chest with 26.3's
 * {@code BonusChestFeature} (20w14 feature palette index 64), which is the only chest that gets
 * {@code BuiltInLootTables.SPAWN_BONUS_CHEST}. Two independent, default-off switches act on
 * <b>those chests only</b> - every structure chest is left exactly as vanilla:
 *
 * <ol>
 *   <li>{@code loot.chestSwap} (M39, now bonus-only): each <b>biome</b> of the random dimension draws
 *       1-2 loot table kinds from {@code loot.chestPool} plus its own replacement probability; a bonus
 *       chest generated in that biome is replaced with one of those kinds when its position hash falls
 *       below the probability. Decision granularity moved from dimension to biome in M40 because the
 *       user reported that one table set for a whole dimension was not "20w14 enough" - and that the
 *       M39 swap had been hitting <b>structure</b> chests, which is now impossible (bonus-only gate).</li>
 *   <li>{@code loot.singleItem} (M40 item 4, default off; reworked by M42-A): a deterministic
 *       per-biome share ({@code loot.singleItemBiomeShare}, permille, default 500 = half of all
 *       biomes) of the bonus chests becomes a "single-item loot chest": the chest carries the dynamic
 *       loot table {@link SingleItemLootTable#TABLE} (one weight-1 entry per item of
 *       {@code loot.singleItemPool}) plus a deterministic seed, and its {@code Items} list stays
 *       empty. 26.3 rolls exactly one survival-obtainable item when the chest is first opened, so a
 *       spectator right-click gets the vanilla "loot not generated yet" message instead of seeing an
 *       item that already exists. No block/world palette subset is consulted (see
 *       {@link SingleItemPool}).</li>
 * </ol>
 *
 * <p>Both switches are independent: a single-item biome wins, a non-single-item biome still swaps its
 * table when {@code loot.chestSwap} is on, and with both off the injection returns on its first
 * check (byte-for-byte vanilla bonus chests).
 *
 * <h2>Keys and defaults</h2>
 *
 * <table>
 *   <caption>config/infinity.properties keys</caption>
 *   <tr><th>key</th><th>default</th><th>meaning</th></tr>
 *   <tr><td>{@code loot.chestSwap}</td><td>{@code false}</td>
 *       <td>master switch of the bonus-chest loot table swap; off = no bonus chest is modified</td></tr>
 *   <tr><td>{@code loot.chestChance.min/max}</td><td>{@code 0.05 / 0.25}</td>
 *       <td>range the per-biome replacement probability is drawn from (one value per biome,
 *       {@code 0} = never replace, {@code 1} = replace every bonus chest of that biome)</td></tr>
 *   <tr><td>{@code loot.chestKinds.min/max}</td><td>{@code 1 / 2}</td>
 *       <td>range the per-biome number of loot table kinds is drawn from (clamped to
 *       {@code 1..poolSize}); this is the "1-2 kinds per biome, never dozens" guarantee</td></tr>
 *   <tr><td>{@code loot.chestPool}</td><td>33 vanilla chest tables</td>
 *       <td>comma separated loot table ids the kinds are drawn from; a missing id is skipped with a
 *       WARN, only {@code chests/} tables are accepted (a chest may only be filled with a chest
 *       param-set table)</td></tr>
 *   <tr><td>{@code loot.chestExclude}</td><td>empty</td>
 *       <td>comma separated ids that must never be used as a replacement target; putting
 *       {@code minecraft:chests/spawn_bonus_chest} here also disables the swap at the config level
 *       (the gate refuses to replace an excluded original table)</td></tr>
 *   <tr><td>{@code loot.singleItem}</td><td>{@code false}</td>
 *       <td>M40 item 4 master switch: hit biomes get bonus chests with the dynamic single-item loot
 *       table ({@link SingleItemLootTable}); the item is rolled when the chest is opened. Off = zero
 *       change</td></tr>
 *   <tr><td>{@code loot.singleItemBiomeShare}</td><td>{@code 500}</td>
 *       <td>permille of biomes (0..1000) whose bonus chests become single-item loot chests; clamped,
 *       and {@code min>max} cannot happen because it is a single value</td></tr>
 *   <tr><td>{@code loot.singleItemPool}</td><td>{@code default}</td>
 *       <td>item ids that become the entries of the dynamic single-item loot table; the sentinel
 *       {@code default} means the bundled survival-obtainable pool ({@link SingleItemPool#RESOURCE_PATH},
 *       1513 ids; the M40 wave-1 audit M1 removed the three self-drop-only ids
 *       {@code petrified_oak_slab}, {@code player_head} and {@code dragon_head}, and
 *       {@code gen_single_item_pool.py --check} keeps it in sync). A user list is comma separated
 *       (mod items are allowed); unknown ids and {@code minecraft:air} are skipped with a WARN. An
 *       empty pool disables item 4.</td></tr>
 * </table>
 *
 * <p>Every key is memoised by {@link TuningSupport} (first read wins for the JVM's lifetime) and is
 * appended to {@code config/infinity.properties} with its comment on first use, exactly like the other
 * M39/M40 tuning areas. The pure decision code lives in {@link LootSwap}; this class only owns the key
 * names, defaults and parsing of the two range pairs and the permille value.
 *
 * <p><b>M40 change:</b> the M39 built-in exclusion of {@code minecraft:chests/spawn_bonus_chest} is
 * gone - that exclusion was exactly why the user's bonus chests were never touched. The config key
 * keeps its "never replace/never use" meaning instead.
 */
public final class LootTuning {

    private LootTuning() {}

    // ---------------------------------------------------------------------------------------
    // Keys
    // ---------------------------------------------------------------------------------------

    /** Master switch: swap the loot table of random-dimension bonus chests. Default off. */
    public static final String SWAP_KEY = "loot.chestSwap";

    /** Lower end of the per-biome replacement probability range, 0..1. */
    public static final String CHANCE_MIN_KEY = "loot.chestChance.min";

    /** Upper end of the per-biome replacement probability range, 0..1. */
    public static final String CHANCE_MAX_KEY = "loot.chestChance.max";

    /** Lower end of the per-biome loot table kind count range, 1..64. */
    public static final String KINDS_MIN_KEY = "loot.chestKinds.min";

    /** Upper end of the per-biome loot table kind count range, 1..64. */
    public static final String KINDS_MAX_KEY = "loot.chestKinds.max";

    /** Comma separated loot table ids the per-biome kinds are drawn from. */
    public static final String POOL_KEY = "loot.chestPool";

    /** Comma separated loot table ids that must never be used as a replacement. */
    public static final String EXCLUDE_KEY = "loot.chestExclude";

    /** M40 item 4 master switch: single-item loot chests (item rolled on open). Default off. */
    public static final String SINGLE_ITEM_KEY = "loot.singleItem";

    /** Permille of biomes whose bonus chests become single-item chests, 0..1000. Default 500. */
    public static final String SINGLE_ITEM_SHARE_KEY = "loot.singleItemBiomeShare";

    /** Comma separated item ids of the dynamic single-item loot table, or {@value SingleItemPool#DEFAULT_SENTINEL}. */
    public static final String SINGLE_ITEM_POOL_KEY = "loot.singleItemPool";

    // ---------------------------------------------------------------------------------------
    // Defaults
    // ---------------------------------------------------------------------------------------

    /** Default {@code loot.chestSwap}: the swap is off until gameplay turns it on. */
    public static final boolean DEFAULT_SWAP = false;
    /** Default {@code loot.chestChance.min}: ~5 % of a biome's bonus chests. */
    public static final double DEFAULT_CHANCE_MIN = 0.05;
    /** Default {@code loot.chestChance.max}: ~25 % of a biome's bonus chests. */
    public static final double DEFAULT_CHANCE_MAX = 0.25;
    /** Default {@code loot.chestKinds.min}: at least one kind per biome. */
    public static final int DEFAULT_KINDS_MIN = 1;
    /** Default {@code loot.chestKinds.max}: at most two kinds per biome. */
    public static final int DEFAULT_KINDS_MAX = 2;

    /**
     * Default {@code loot.chestPool}: mixed vanilla + rare chest tables.
     *
     * <p>Deliberately starts with the tables the user named in M39 ({@code bastion_treasure},
     * {@code end_city_treasure}, the three {@code stronghold_*} tables, {@code woodland_mansion},
     * {@code ancient_city}) followed by the ordinary structure tables (dungeon, mineshaft, temples,
     * shipwreck, ruins, village, trial chambers, ...). Every id is a 26.3 built-in chest table
     * ({@code BuiltInLootTables#all()} at runtime); one that a future 26.x renamed is skipped with a
     * WARN instead of being used.
     */
    public static final String DEFAULT_POOL = String.join(",",
            "minecraft:chests/bastion_treasure",
            "minecraft:chests/end_city_treasure",
            "minecraft:chests/stronghold_library",
            "minecraft:chests/stronghold_crossing",
            "minecraft:chests/stronghold_corridor",
            "minecraft:chests/woodland_mansion",
            "minecraft:chests/ancient_city",
            "minecraft:chests/ancient_city_ice_box",
            "minecraft:chests/simple_dungeon",
            "minecraft:chests/abandoned_mineshaft",
            "minecraft:chests/desert_pyramid",
            "minecraft:chests/jungle_temple",
            "minecraft:chests/igloo_chest",
            "minecraft:chests/shipwreck_treasure",
            "minecraft:chests/shipwreck_supply",
            "minecraft:chests/underwater_ruin_small",
            "minecraft:chests/underwater_ruin_big",
            "minecraft:chests/buried_treasure",
            "minecraft:chests/pillager_outpost",
            "minecraft:chests/nether_bridge",
            "minecraft:chests/ruined_portal",
            "minecraft:chests/bastion_other",
            "minecraft:chests/village/village_armorer",
            "minecraft:chests/village/village_weaponsmith",
            "minecraft:chests/village/village_temple",
            "minecraft:chests/village/village_plains_house",
            "minecraft:chests/village/village_desert_house",
            "minecraft:chests/village/village_savanna_house",
            "minecraft:chests/village/village_snowy_house",
            "minecraft:chests/village/village_taiga_house",
            "minecraft:chests/trial_chambers/reward",
            "minecraft:chests/trial_chambers/reward_rare",
            "minecraft:chests/trial_chambers/supply");

    /**
     * Default {@code loot.chestExclude}: empty.
     *
     * <p>M39 added a built-in exclusion of the spawn bonus chest here; M40 removed it (it made the
     * requested replacement impossible). The list now means "never use these tables as a
     * replacement", and an id that matches the chest's <b>original</b> table (i.e.
     * {@code minecraft:chests/spawn_bonus_chest}) configures the swap off.
     */
    public static final String DEFAULT_EXCLUDE = "";

    /** Default {@code loot.singleItem}: off, so item 4 is zero behaviour change until gameplay opts in. */
    public static final boolean DEFAULT_SINGLE_ITEM = false;

    /** Default {@code loot.singleItemBiomeShare}: 500 permille = half of the biomes. */
    public static final int DEFAULT_SINGLE_ITEM_SHARE = 500;

    /** Default {@code loot.singleItemPool}: the bundled full survival-obtainable item pool. */
    public static final String DEFAULT_SINGLE_ITEM_POOL = SingleItemPool.DEFAULT_SENTINEL;

    static {
        TuningSupport.define(SWAP_KEY, Boolean.toString(DEFAULT_SWAP),
                "swap the loot table of random-dimension bonus chests (spawn_bonus_chest only; "
                        + "structure chests are never touched): false (default, vanilla)");
        TuningSupport.define(CHANCE_MIN_KEY, Double.toString(DEFAULT_CHANCE_MIN),
                "lowest per-biome bonus-chest replacement probability (0..1); each biome draws one "
                        + "value in chance.min..chance.max");
        TuningSupport.define(CHANCE_MAX_KEY, Double.toString(DEFAULT_CHANCE_MAX),
                "highest per-biome bonus-chest replacement probability (0..1)");
        TuningSupport.define(KINDS_MIN_KEY, Integer.toString(DEFAULT_KINDS_MIN),
                "fewest loot table kinds a biome may draw from the pool (1..64); the user-visible "
                        + "guarantee is 1-2 kinds, never dozens");
        TuningSupport.define(KINDS_MAX_KEY, Integer.toString(DEFAULT_KINDS_MAX),
                "most loot table kinds a biome may draw from the pool (1..64), clamped to the pool "
                        + "size");
        TuningSupport.define(POOL_KEY, DEFAULT_POOL,
                "comma separated chest loot table ids a biome draws its 1-2 kinds from; an id that is "
                        + "not a 26.3 built-in chest table is skipped with a WARN");
        TuningSupport.define(EXCLUDE_KEY, DEFAULT_EXCLUDE,
                "comma separated loot table ids that must never be used as a replacement; putting "
                        + "minecraft:chests/spawn_bonus_chest here disables the swap");
        TuningSupport.define(SINGLE_ITEM_KEY, Boolean.toString(DEFAULT_SINGLE_ITEM),
                "turn a share of the bonus chests into single-item loot chests (the chest carries a "
                        + "loot table built from loot.singleItemPool; the one item is rolled when the "
                        + "chest is opened): false (default, no change)");
        TuningSupport.define(SINGLE_ITEM_SHARE_KEY, Integer.toString(DEFAULT_SINGLE_ITEM_SHARE),
                "permille of biomes (0..1000) whose bonus chests become single-item chests; 500 = "
                        + "half of the biomes");
        TuningSupport.define(SINGLE_ITEM_POOL_KEY, DEFAULT_SINGLE_ITEM_POOL,
                "comma separated item ids of the single-item pool, or 'default' for the bundled "
                        + "survival-obtainable pool; unknown ids are skipped with a WARN");
    }

    // ---------------------------------------------------------------------------------------
    // Readers
    // ---------------------------------------------------------------------------------------

    /** {@code loot.chestSwap}; {@code false} by default. */
    public static boolean swapEnabled() {
        return TuningSupport.flag(SWAP_KEY, DEFAULT_SWAP);
    }

    /** {@code loot.chestChance.min/max}, repaired to {@code min <= max}, clamped to {@code 0..1}. */
    public static double[] chanceRange() {
        return TuningSupport.decimalRange(CHANCE_MIN_KEY, DEFAULT_CHANCE_MIN,
                CHANCE_MAX_KEY, DEFAULT_CHANCE_MAX, 0.0, 1.0);
    }

    /** {@code loot.chestKinds.min/max}, repaired to {@code min <= max}, clamped to {@code 1..64}. */
    public static int[] kindsRange() {
        return TuningSupport.integerRange(KINDS_MIN_KEY, DEFAULT_KINDS_MIN,
                KINDS_MAX_KEY, DEFAULT_KINDS_MAX, 1, 64);
    }

    /** {@code loot.chestPool} (trimmed; empty falls back to {@link #DEFAULT_POOL}). */
    public static String poolText() {
        return TuningSupport.text(POOL_KEY, DEFAULT_POOL);
    }

    /** {@code loot.chestExclude} (trimmed; empty is the default). */
    public static String excludeText() {
        return TuningSupport.text(EXCLUDE_KEY, DEFAULT_EXCLUDE);
    }

    /** {@code loot.singleItem}; {@code false} by default. */
    public static boolean singleItemEnabled() {
        return TuningSupport.flag(SINGLE_ITEM_KEY, DEFAULT_SINGLE_ITEM);
    }

    /** {@code loot.singleItemBiomeShare}, clamped to {@code 0..1000} permille. */
    public static int singleItemSharePermille() {
        return TuningSupport.integer(SINGLE_ITEM_SHARE_KEY, DEFAULT_SINGLE_ITEM_SHARE, 0, 1000);
    }

    /** {@code loot.singleItemPool} (trimmed; empty falls back to the bundled default pool). */
    public static String singleItemPoolText() {
        return TuningSupport.text(SINGLE_ITEM_POOL_KEY, DEFAULT_SINGLE_ITEM_POOL);
    }
}
