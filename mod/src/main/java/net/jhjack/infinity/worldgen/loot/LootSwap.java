package net.jhjack.infinity.worldgen.loot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.jhjack.infinity.server.RandomDimensions;
import net.jhjack.infinity.world.DimensionManager;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jspecify.annotations.Nullable;

/**
 * The pure, deterministic decision of the M40 random-dimension <b>bonus chest</b> loot rework, plus
 * the small caches the mixin needs.
 *
 * <h2>Which chests are targeted (M40 item 3 - the user's main bug report)</h2>
 * Only the chest that 26.3's {@code BonusChestFeature} places counts as a bonus chest: its
 * {@code setLootTable} call carries exactly {@link BuiltInLootTables#SPAWN_BONUS_CHEST}. The M39
 * implementation swapped every generated structure chest instead (the user: "the swapped chests are
 * structure chests, not the bonus chest"), and it had the bonus table on its built-in exclusion list,
 * so a bonus chest could never be touched. M40 is the opposite:
 *
 * <ul>
 *   <li>{@link #outcome} returns {@code null} for <b>every</b> original table other than
 *       {@code minecraft:chests/spawn_bonus_chest}: structure chests, template NBT chests, dungeon
 *       chests, barrels, ... are byte-for-byte vanilla again;</li>
 *   <li>the bonus chest, placed by 20w14 feature palette index 64
 *       ({@code EndGroup.java} {@code case 64 -> new BonusChestFeature()} / {@code FeaturePalette}
 *       index table), runs inside {@code ChunkGenerator#applyBiomeDecoration}, which is the generation
 *       scope opened by {@code LootGenerationScopeMixin}; its {@code setLootTable} is therefore
 *       visible;</li>
 *   <li>the M39 {@code ALWAYS_EXCLUDE} entry for the bonus table is gone: {@code loot.chestExclude}
 *       now only means "never use as a replacement" and "never replace an original listed there",
 *       so listing the bonus table itself is the config-level off switch.</li>
 * </ul>
 *
 * <h2>Per-biome determinism (M40 item 3: 逐维度 -> 逐群系)</h2>
 * The M39 plan was one 1-2 table set per <b>dimension</b>. M40 keys the plan by the <b>biome identifier
 * of the chest position</b> ({@code WorldGenLevel#getBiome(pos).unwrapKey().identifier()}, e.g.
 * {@code minecraft:plains} or the generated {@code _generated:<old id>}) instead. Every value is a
 * stable SplitMix64 ({@link Seeds#mix64}) of that identifier string - no {@code identityHashCode},
 * no {@code Random}, no clock - so the same biome always gets the same 1-2 tables and probability,
 * across chunks, dimensions, servers and restarts:
 *
 * <pre>
 * biomeSeed(key)      = mix64(salt ^ len) followed by mix64(state + GOLDEN*(i+1) + char_i) per char
 * kindState           = biomeSeed(KIND_SALT, key)
 * kindCount           = kinds.min + floorMod(kindState &gt;&gt;&gt; 33, kinds.max-kinds.min+1)  // clamp 1..poolSize
 * chanceState         = biomeSeed(CHANCE_SALT, key)
 * chance              = chance.min + (chance.max-chance.min) * ((chanceState &gt;&gt;&gt; 11) * 2^-53)
 * tables              = Fisher-Yates over the pool, driven by biomeSeed(PICK_SALT, key), first kindCount
 * boxHash             = mix64(biomeSeed(BOX_SALT, key) ^ pos.asLong())
 * roll                = floorMod(boxHash, 1000) / 1000.0     // replace when roll &lt; chance
 * target              = tables[floorMod(mix64(boxHash ^ INDEX_SALT) &gt;&gt;&gt; 32, kindCount)]
 * seed                = mix64(biomeSeed(SEED_SALT, key) ^ pos.asLong())   // never 0
 * </pre>
 *
 * <p>The loot seed is re-applied after every {@code setLootTable}/{@code setLootTableSeed} pair the
 * structure code performs, so a swapped bonus chest's contents are stable for the same (biome,
 * position) even when the feature's own {@link net.minecraft.util.RandomSource} changes.
 *
 * <h2>Single-item bonus chests (M40 item 4, reworked by M42-A, default off)</h2>
 * A deterministic per-biome share ({@code loot.singleItemBiomeShare}, permille, default 500 = half of
 * the biomes) marks a biome as a "single-item biome" ({@link #singleItemBiome}). For every bonus chest
 * generated in such a biome the mixin now attaches a <b>real loot table</b> - the dynamic
 * {@link SingleItemLootTable} key {@code infinity:chests/bonus_single_item} - plus the deterministic
 * per-chest seed, and leaves the chest's {@code Items} list empty:
 *
 * <pre>
 * shareRoll   = floorMod(mix64(biomeSeed(SHARE_SALT, key)), 1000)   // &lt; share ? hit
 * table+seed  = SingleItemLootTable.TABLE + deterministicSeed(key, pos)
 * </pre>
 *
 * <p>26.3 then rolls exactly one item out of that table when the chest is first opened
 * ({@code RandomizableContainer#unpackLootTable} -> {@code LootTable#fill(..., seed)}), so before the
 * first open the chest is an ordinary un-generated loot chest: a spectator right-click gets the vanilla
 * overlay message {@code container.spectatorCantOpen} ("Unable to open. Loot not generated yet.") and
 * no {@code Items} exist in its NBT. This replaces the M40 write of one pre-filled
 * {@link net.minecraft.world.item.ItemStack} at generation time, which had made that item visible to
 * spectators (a cleared table means {@code canOpen} ignores the spectator flag).
 *
 * <p>The table's entries are the <b>full survival-obtainable item pool</b>
 * ({@value SingleItemPool#RESOURCE_PATH}, 1513 ids; the M40 wave-1 audit M1 removed
 * {@code petrified_oak_slab}, {@code player_head} and {@code dragon_head} because 26.3 only has their
 * own block loot table and never creates them), one weight-1 entry each; no block palette, block subset
 * or dimension palette is consulted, so a single-item chest can never be limited to "blocks that
 * dimension happens to use". A user-configured {@code loot.singleItemPool} becomes the table's entries
 * too (see {@link SingleItemLootTable}). A single-item biome wins over the table swap; a
 * non-single-item biome still gets the item-3 treatment when {@code loot.chestSwap} is on, and both
 * features off is byte-for-byte vanilla.
 *
 * <h2>Where the generation scope comes from</h2>
 * The mixin only runs inside {@link #generationScope()}, a thread-local opened at HEAD of
 * {@code ChunkGenerator#applyBiomeDecoration} by {@code LootGenerationScopeMixin}. 26.3 builds
 * worldgen block entities inside a {@code ProtoChunk} and only attaches a {@code Level} when the
 * chunk becomes a {@code LevelChunk}, so {@code BlockEntity#getLevel()} is <b>null</b> on the
 * generation path - and equally null when a chest is loaded from disk
 * ({@code SerializableChunkData#postLoadChunk} calls {@code BlockEntity#loadStatic} before
 * {@code LevelChunk#setBlockEntity}). The scope therefore stores both the {@link WorldGenLevel}
 * (needed for {@code getBiome(pos)} during decoration) and the {@link ServerLevel} (needed for the
 * random-dimension identity test and the diagnostic dimension id). Chests placed or loaded outside
 * worldgen are never touched.
 *
 * <h2>Caches</h2>
 * <ul>
 *   <li>{@link #plan} caches one {@link Plan} per biome key; {@link #singleItemBiome} one boolean per
 *       biome key; both are process-lifetime, {@link #resetCache()} for tests;</li>
 *   <li>{@link #pool()} caches the parsed loot table pool, {@link #itemPool()} the parsed item pool
 *       until the corresponding config text changes;</li>
 *   <li>{@link SingleItemLootTable} caches the decoded single-item {@link LootTable} per item-pool
 *       text (built on the first open, decoded through the 26.3 loot-table codec); it is reset by
 *       {@link #resetCache()} too;</li>
 *   <li>the generation scope is a {@link ThreadLocal} because decoration runs on the
 *       {@code Worker-Main-*} pool, several dimensions/chunks in parallel.</li>
 * </ul>
 */
public final class LootSwap {

    private LootSwap() {}

    // ---------------------------------------------------------------------------------------
    // Salts and constants
    // ---------------------------------------------------------------------------------------

    /**
     * Base salt of {@link #stableBiomeSeed(long, String)}: every derived value mixes this with the
     * biome identifier's characters. {@code "BIOM"}.
     */
    public static final long BIOME_SEED_SALT = 0x42494F4DL;

    /** Per-biome kind-count draw salt. {@code "LOOT"} (kept from M39's formula). */
    public static final long KIND_SALT = 0x4C4F4F54L;

    /** Per-biome replacement probability salt. {@code "CHANC"}. */
    public static final long CHANCE_SALT = 0x4348414E43L;

    /** Per-biome pool Fisher-Yates salt. {@code "PICK"}. */
    public static final long PICK_SALT = 0x5049434BL;

    /** Per-(biome, chest) roll salt. {@code "BOXL"}. */
    public static final long BOX_SALT = 0x424F584CL;

    /** Per-chest target index salt. {@code "INDX"}. */
    public static final long INDEX_SALT = 0x494E44584CL;

    /** Per-(biome, chest) loot seed salt. {@code "SEED"}. */
    public static final long SEED_SALT = 0x53454544L;

    /** Per-biome single-item share salt. {@code "SHARE"}. */
    public static final long SHARE_SALT = 0x5348415245L;

    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    private static final double UNIT = 0x1.0p-53; // 2^-53, one double's worth of randomness
    /** {@code LootTable#RANDOMIZE_SEED} is {@code 0L}, i.e. "pick a random seed"; never emit 0. */
    private static final long NON_ZERO_SEED = 0x4C4F4F5453454544L;

    /** The only original loot table that is allowed to be replaced (26.3's bonus chest feature). */
    public static final ResourceKey<LootTable> BONUS_CHEST_TABLE = BuiltInLootTables.SPAWN_BONUS_CHEST;

    private static final System.Logger LOG = System.getLogger("infinity.loot");

    // ---------------------------------------------------------------------------------------
    // Values
    // ---------------------------------------------------------------------------------------

    /**
     * One biome's loot swap plan.
     *
     * @param biomeKey       canonical identifier string of the biome ({@link #biomePlanKey})
     * @param tables         the 1-2 loot tables every replaced bonus chest may become (sorted, stable)
     * @param replaceChance  the per-biome probability a bonus chest is replaced, {@code 0..1}
     * @param kindCount      {@code tables.size()}; kept for the single-line diagnostic
     */
    public record Plan(String biomeKey, List<ResourceKey<LootTable>> tables, double replaceChance,
                       int kindCount) {

        public Plan {
            tables = List.copyOf(tables == null ? List.of() : tables);
            if (biomeKey == null) {
                throw new IllegalArgumentException("biomeKey must not be null");
            }
            if (replaceChance < 0.0 || replaceChance > 1.0) {
                throw new IllegalArgumentException("chance out of 0..1: " + replaceChance);
            }
            if (kindCount != tables.size()) {
                throw new IllegalArgumentException("kindCount " + kindCount + " != "
                        + tables.size() + " tables");
            }
        }
    }

    /** The replacement: the table the bonus chest becomes and the deterministic loot seed to use. */
    public record Decision(ResourceKey<LootTable> table, long seed) {

        public Decision {
            if (table == null) {
                throw new IllegalArgumentException("target table must not be null");
            }
        }
    }

    /**
     * One single-item chest decision: the dynamic loot table key to attach and the deterministic
     * per-chest seed that makes the roll stable. The table is built once by
     * {@link SingleItemLootTable}; the item itself is rolled by 26.3 when the chest is first opened,
     * never at generation time (M42-A).
     */
    public record SingleItemDecision(ResourceKey<LootTable> table, long seed) {

        public SingleItemDecision {
            if (table == null) {
                throw new IllegalArgumentException("single-item table must not be null");
            }
        }
    }

    /**
     * The worldgen scope of the current thread: {@code worldgen} is needed for
     * {@code getBiome(pos)} during decoration, {@code server} for the random-dimension test.
     */
    public record GenerationScope(WorldGenLevel worldgen, ServerLevel server) {}

    // ---------------------------------------------------------------------------------------
    // State (process lifetime; resetCache() for tests)
    // ---------------------------------------------------------------------------------------

    /** biomeKey -> plan; computed once per biome and then reused by every bonus chest in it. */
    private static final ConcurrentHashMap<String, Plan> PLANS = new ConcurrentHashMap<>();
    /** biomeKeys whose plan line was already printed (one INFO line per biome, not per chest). */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();
    /** biomeKey -> whether its bonus chests are single-item chests (item 4 share cache). */
    private static final ConcurrentHashMap<String, Boolean> SINGLE_ITEM_BIOMES =
            new ConcurrentHashMap<>();
    /** The parsed loot table pool; re-parsed only when the config text changes. */
    private static volatile LootTablePool.Pool cachedPool;
    private static volatile String cachedPoolKey;
    /** The parsed single-item pool (runtime validation); re-parsed only when the text changes. */
    private static volatile SingleItemPool.Pool cachedItemPool;
    private static volatile String cachedItemPoolKey;
    /** The declared single-item pool (no registry validation) used by {@link #describe()} only. */
    private static volatile SingleItemPool.Pool cachedDeclaredItemPool;
    private static volatile String cachedDeclaredItemPoolKey;
    /** The generation scope of the thread: only set while {@code applyBiomeDecoration} runs. */
    private static final ThreadLocal<GenerationScope> GENERATION = new ThreadLocal<>();
    private static final AtomicLong SWAPS = new AtomicLong();
    private static final AtomicLong SINGLE_ITEMS = new AtomicLong();
    private static final AtomicLong BONUS_CHESTS = new AtomicLong();
    private static final AtomicLong GENERATION_CALLS = new AtomicLong();
    private static final AtomicBoolean ERROR_LOGGED = new AtomicBoolean();

    // ---------------------------------------------------------------------------------------
    // Config gates and caches
    // ---------------------------------------------------------------------------------------

    /** {@code loot.chestSwap}; the bonus chest table swap is off by default. */
    public static boolean swapEnabled() {
        return LootTuning.swapEnabled();
    }

    /** {@code loot.singleItem}; the single-item bonus chest is off by default. */
    public static boolean singleItemEnabled() {
        return LootTuning.singleItemEnabled();
    }

    /** Whether <b>either</b> M40 loot switch is on; the generation scope is only opened then. */
    public static boolean featureEnabled() {
        return swapEnabled() || singleItemEnabled();
    }

    /**
     * The parsed loot table pool of this JVM. Parsed lazily on first use ({@code loot.chestSwap=true}
     * only) and cached until the {@code loot.chestPool}/{@code loot.chestExclude} text changes.
     */
    public static LootTablePool.Pool pool() {
        String poolText = LootTuning.poolText();
        String excludeText = LootTuning.excludeText();
        String key = poolText + '\u0000' + excludeText;
        LootTablePool.Pool cached = cachedPool;
        if (cached != null && key.equals(cachedPoolKey)) {
            return cached;
        }
        LootTablePool.Pool resolved = LootTablePool.parse(poolText, excludeText);
        cachedPool = resolved;
        cachedPoolKey = key;
        return resolved;
    }

    /**
     * The parsed single-item pool with the runtime item-registry validation (WARN+skip for ids this
     * version does not know). Only resolved when {@code loot.singleItem=true} reaches a bonus chest.
     */
    public static SingleItemPool.Pool itemPool() {
        String text = LootTuning.singleItemPoolText();
        SingleItemPool.Pool cached = cachedItemPool;
        if (cached != null && text.equals(cachedItemPoolKey)) {
            return cached;
        }
        SingleItemPool.Pool resolved = SingleItemPool.parse(text, SingleItemPool::itemExists);
        cachedItemPool = resolved;
        cachedItemPoolKey = text;
        return resolved;
    }

    /**
     * The declared single-item pool for diagnostics: same parsing but no registry lookup, so a
     * {@code /infinity perf loot} line shows the configured size even when a datapack changed an
     * id. (The runtime pool can only be smaller, never larger.)
     */
    public static SingleItemPool.Pool declaredItemPool() {
        String text = LootTuning.singleItemPoolText();
        SingleItemPool.Pool cached = cachedDeclaredItemPool;
        if (cached != null && text.equals(cachedDeclaredItemPoolKey)) {
            return cached;
        }
        SingleItemPool.Pool resolved = SingleItemPool.parse(text, id -> true);
        cachedDeclaredItemPool = resolved;
        cachedDeclaredItemPoolKey = text;
        return resolved;
    }

    // ---------------------------------------------------------------------------------------
    // Per-biome stable identity (pure functions, unit-testable without a level)
    // ---------------------------------------------------------------------------------------

    /**
     * The canonical plan key of a biome identifier: {@code Identifier#toString()} (for the generated
     * random-dimension biomes this is {@code _generated:<old id>}, for vanilla biomes
     * {@code minecraft:<path>}). Pure; the cache key and the log line use exactly this string.
     */
    public static @Nullable String biomePlanKey(@Nullable Identifier biome) {
        return biome == null ? null : biome.toString();
    }

    /** The plan key of a live biome holder, or {@code null} when the holder is unkeyed. */
    public static @Nullable String biomePlanKey(@Nullable Holder<Biome> biome) {
        if (biome == null) {
            return null;
        }
        try {
            Optional<ResourceKey<Biome>> key = biome.unwrapKey();
            return key.map(holderKey -> biomePlanKey(holderKey.identifier())).orElse(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The stable per-biome plan seed: SplitMix64 chained over every character of the identifier with
     * an independent salt. Pure function of the string, i.e. identical in every JVM/restart, and
     * independent of {@code String#hashCode} / identity hash codes.
     */
    public static long biomePlanSeed(@Nullable String biomeKey) {
        return stableBiomeSeed(BIOME_SEED_SALT, biomeKey);
    }

    /**
     * {@link #biomePlanSeed} with another salt, for the other per-biome draws (kind count, chance,
     * table pick, box roll, loot seed, single-item share/item). One char of the identifier changes
     * all of them deterministically.
     */
    public static long stableBiomeSeed(long salt, @Nullable String biomeKey) {
        String text = biomeKey == null ? "" : biomeKey;
        long state = Seeds.mix64(salt ^ (long) text.length());
        for (int i = 0; i < text.length(); i++) {
            state = Seeds.mix64(state + GOLDEN * (long) (i + 1) + (long) text.charAt(i));
        }
        return state;
    }

    // ---------------------------------------------------------------------------------------
    // Per-biome plan
    // ---------------------------------------------------------------------------------------

    /** The plan of one biome, without a dimension hint for the log line (unit tests). */
    public static Plan plan(String biomeKey, LootTablePool.@Nullable Pool pool) {
        return plan(biomeKey, pool, DimensionManager.NO_ID);
    }

    /**
     * The plan of one biome: the 1-2 kinds and the replacement probability, both pure functions of the
     * biome identifier (and the current tuning ranges). Cached; the first computation logs the biome's
     * line once (with the dimension that first used it as a hint).
     */
    public static Plan plan(String biomeKey, LootTablePool.@Nullable Pool pool, int dimIdHint) {
        Plan existing = PLANS.get(biomeKey);
        if (existing != null) {
            return existing;
        }
        Plan plan = PLANS.computeIfAbsent(biomeKey, key -> buildPlan(key, pool));
        logPlan(plan, dimIdHint);
        return plan;
    }

    private static Plan buildPlan(String biomeKey, LootTablePool.@Nullable Pool pool) {
        List<ResourceKey<LootTable>> available = pool == null ? List.of() : pool.tables();
        int[] kinds = LootTuning.kindsRange();
        int span = kinds[1] - kinds[0] + 1;
        long kindState = stableBiomeSeed(KIND_SALT, biomeKey);
        int kindCount = kinds[0] + Math.floorMod((int) (kindState >>> 33), span);
        if (kindCount > available.size()) {
            kindCount = available.size();
        }
        if (kindCount < 0) {
            kindCount = 0;
        }

        double[] chance = LootTuning.chanceRange();
        long chanceState = stableBiomeSeed(CHANCE_SALT, biomeKey);
        double replaceChance = chance[0]
                + (chance[1] - chance[0]) * ((chanceState >>> 11) * UNIT);

        List<ResourceKey<LootTable>> selected = selectTables(available, kindCount, biomeKey);
        return new Plan(biomeKey, selected, replaceChance, selected.size());
    }

    /**
     * Fisher-Yates over the pool indices (SplitMix64 driven, the same pattern as
     * {@code ModernFeatures#pickIds}), then the first {@code count} indices sorted by canonical pool
     * order so the returned list - and therefore the log line - is stable.
     */
    private static List<ResourceKey<LootTable>> selectTables(List<ResourceKey<LootTable>> available,
                                                             int count, String biomeKey) {
        int size = available.size();
        if (count <= 0 || size == 0) {
            return List.of();
        }
        int[] order = new int[size];
        for (int i = 0; i < size; i++) {
            order[i] = i;
        }
        long state = stableBiomeSeed(PICK_SALT, biomeKey);
        for (int i = size - 1; i > 0; i--) {
            state = Seeds.mix64(state + GOLDEN);
            int j = Math.floorMod((int) (state >>> 32), i + 1);
            int swapped = order[i];
            order[i] = order[j];
            order[j] = swapped;
        }
        int[] chosen = Arrays.copyOf(order, Math.min(count, size));
        Arrays.sort(chosen);
        List<ResourceKey<LootTable>> result = new ArrayList<>(chosen.length);
        for (int index : chosen) {
            result.add(available.get(index));
        }
        return List.copyOf(result);
    }

    /** One INFO line per biome on first use; disabled runs never reach this method. */
    private static void logPlan(Plan plan, int dimIdHint) {
        if (!LOGGED.add(plan.biomeKey())) {
            return;
        }
        try {
            List<String> ids = new ArrayList<>(plan.tables().size());
            for (ResourceKey<LootTable> table : plan.tables()) {
                ids.add(table.identifier().toString());
            }
            String dim = dimIdHint == DimensionManager.NO_ID
                    ? "(unknown)" : DimensionManager.dimensionIdentifier(dimIdHint).toString();
            LOG.log(System.Logger.Level.INFO, "[loot] biome=" + plan.biomeKey() + " dim=" + dim
                    + " tables=" + ids
                    + " chance=" + String.format(Locale.ROOT, "%.4f", plan.replaceChance())
                    + " kindCount=" + plan.kindCount());
        } catch (Throwable ignored) {
            // A logger backend is optional (unit tests); the plan itself is already built.
        }
    }

    // ---------------------------------------------------------------------------------------
    // Per-chest decisions
    // ---------------------------------------------------------------------------------------

    /**
     * The bonus chest loot table swap decision (M40 item 3).
     *
     * <p>Returns {@code null} ("keep the original table") when:
     * <ul>
     *   <li>{@code loot.chestSwap=false} (the default; zero behaviour change),</li>
     *   <li>the original table is not {@link #BONUS_CHEST_TABLE} - <b>structure chests are never
     *       touched</b>,</li>
     *   <li>the chest has no table / the pool is empty / the original table is excluded by
     *       {@code loot.chestExclude} (that is the config-level off switch),</li>
     *   <li>the original table already is one of this biome's kinds (idempotent re-evaluation),</li>
     *   <li>the per-chest roll is above the biome's replacement probability.</li>
     * </ul>
     *
     * @param dimIdHint  dimension id of the generation scope, for the once-per-biome log line only
     *                   ({@link DimensionManager#NO_ID} in tests)
     * @param biomeKey   {@link #biomePlanKey} of the chest position; {@code null} keeps the table
     * @param posPacked  {@code BlockPos#asLong()} of the chest
     * @param original   the loot table the chest is about to get
     * @param pool       the resolved loot table pool
     * @return the replacement, or {@code null} to keep the original table
     */
    public static @Nullable Decision outcome(int dimIdHint, @Nullable String biomeKey, long posPacked,
                                            @Nullable ResourceKey<LootTable> original,
                                            LootTablePool.@Nullable Pool pool) {
        if (!swapEnabled() || biomeKey == null || original == null || pool == null
                || pool.isEmpty()) {
            return null;
        }
        // M40: bonus chest only. Everything else (structure/template/dungeon/feature chests) keeps its
        // vanilla table; this single comparison is the whole "只换奖励箱" requirement.
        if (!BONUS_CHEST_TABLE.equals(original)) {
            return null;
        }
        if (pool.excluded(original)) {
            return null; // listing the bonus chest in loot.chestExclude turns the swap off
        }
        Plan plan = plan(biomeKey, pool, dimIdHint);
        if (plan.tables().isEmpty() || plan.tables().contains(original)) {
            return null;
        }
        long boxHash = Seeds.mix64(stableBiomeSeed(BOX_SALT, biomeKey) ^ posPacked);
        double roll = (double) Math.floorMod(boxHash, 1000L) / 1000.0;
        if (roll >= plan.replaceChance()) {
            return null;
        }
        int index = Math.floorMod((int) (Seeds.mix64(boxHash ^ INDEX_SALT) >>> 32),
                plan.tables().size());
        Decision decision = new Decision(plan.tables().get(index),
                deterministicSeed(biomeKey, posPacked));
        SWAPS.incrementAndGet();
        return decision;
    }

    /** The deterministic loot seed of one chest: stable for the same biome and position. */
    public static long deterministicSeed(String biomeKey, long posPacked) {
        long seed = Seeds.mix64(stableBiomeSeed(SEED_SALT, biomeKey) ^ posPacked);
        return seed == 0L ? NON_ZERO_SEED : seed;
    }

    // ---------------------------------------------------------------------------------------
    // Single-item chests (M40 item 4, M42-A: dynamic loot table instead of a pre-filled ItemStack)
    // ---------------------------------------------------------------------------------------

    /**
     * Whether this biome's bonus chests are single-item chests: a per-biome SplitMix64 share
     * ({@code loot.singleItemBiomeShare} permille, 0..1000) with its own salt, so the same biome is a
     * single-item biome everywhere and forever. {@code 0} = no biome, {@code 1000} = all biomes.
     */
    public static boolean singleItemBiome(@Nullable String biomeKey) {
        if (biomeKey == null || !singleItemEnabled()) {
            return false;
        }
        return SINGLE_ITEM_BIOMES.computeIfAbsent(biomeKey, key -> {
            int share = LootTuning.singleItemSharePermille();
            if (share <= 0) {
                return false;
            }
            if (share >= 1000) {
                return true;
            }
            long roll = Math.floorMod(Seeds.mix64(stableBiomeSeed(SHARE_SALT, key)), 1000L);
            return roll < (long) share;
        });
    }

    /**
     * The single-item <b>loot-table decision</b> of one bonus chest (M40 item 4, M42-A rework).
     *
     * <p>Returns {@code null} when item 4 is off, the biome is not a single-item biome, or the usable
     * item pool is empty (the chest then falls back to the item-3 table swap / vanilla). On a hit the
     * result is the dynamic {@link SingleItemLootTable} key and the deterministic per-(biome, chest)
     * seed; the mixin attaches both to the chest and leaves its {@code Items} list empty, so 26.3
     * rolls the one item when the chest is first opened and a spectator only sees the vanilla
     * "loot not generated yet" message. The decision is a pure function of (biome identifier, chest
     * position, pool size): the same chest always gets the same table and seed, hence the same item,
     * across restarts and threads.
     *
     * <p>This method is a pure <b>decision</b>: it does not count anything. The diagnostic
     * {@code singleItems} counter is bumped by {@link #noteSingleItem()} only after the mixin actually
     * attached the table + seed to a chest, so a fallback to the table swap can never inflate it.
     *
     * @param biomeKey  {@link #biomePlanKey} of the chest position
     * @param posPacked {@code BlockPos#asLong()} of the chest
     * @param poolSize  the number of items the resolved {@code loot.singleItemPool} holds ({@code 0}
     *                  when the pool is empty/unusable)
     * @return the table key + deterministic seed, or {@code null}
     */
    public static @Nullable SingleItemDecision singleItemDecision(@Nullable String biomeKey,
                                                                 long posPacked, int poolSize) {
        if (!singleItemEnabled() || biomeKey == null || poolSize <= 0
                || !singleItemBiome(biomeKey)) {
            return null;
        }
        return new SingleItemDecision(SingleItemLootTable.TABLE, deterministicSeed(biomeKey, posPacked));
    }

    /**
     * Counts one chest that was <b>actually turned into a single-item loot chest</b> (M42-A): the
     * mixin calls this after it attached {@link SingleItemLootTable#TABLE} and the deterministic seed.
     * The item itself is rolled later, when a player opens the chest. Diagnostics only.
     */
    public static void noteSingleItem() {
        SINGLE_ITEMS.incrementAndGet();
    }

    // ---------------------------------------------------------------------------------------
    // Generation scope (opened by LootGenerationScopeMixin)
    // ---------------------------------------------------------------------------------------

    /**
     * Opens the worldgen scope of the current thread. Called at HEAD of
     * {@code ChunkGenerator#applyBiomeDecoration}; only a random dimension sets the thread-local, so
     * own/gameplay sides pay one flag read per chunk decoration when both switches are off.
     *
     * <p>Deliberately not reentrant: {@code applyBiomeDecoration} is never nested for one thread
     * (chunk generation does not recursively generate other chunks from inside decoration), and the
     * {@code RETURN} hook closes the scope. An exception thrown from the vanilla body leaves the
     * server in a crashed state anyway, so there is no useful recovery path that would need a
     * finally block.
     */
    public static void enterGeneration(@Nullable WorldGenLevel level) {
        if (!featureEnabled()) {
            return;
        }
        GENERATION_CALLS.incrementAndGet();
        ServerLevel server = serverLevelOf(level);
        if (level != null && server != null && RandomDimensions.isRandomDimension(server)) {
            GENERATION.set(new GenerationScope(level, server));
        }
    }

    /** Closes the scope; called at RETURN of {@code ChunkGenerator#applyBiomeDecoration}. */
    public static void exitGeneration(@Nullable WorldGenLevel level) {
        GENERATION.remove();
    }

    /** The random-dimension generation scope of this thread, or {@code null} outside worldgen. */
    public static @Nullable GenerationScope generationScope() {
        return GENERATION.get();
    }

    /** The random-dimension {@link ServerLevel} currently decorating on this thread, or {@code null}. */
    public static @Nullable ServerLevel generationLevel() {
        GenerationScope scope = GENERATION.get();
        return scope == null ? null : scope.server();
    }

    private static @Nullable ServerLevel serverLevelOf(@Nullable WorldGenLevel level) {
        if (level == null) {
            return null;
        }
        if (level instanceof ServerLevel server) {
            return server;
        }
        try {
            return level.getLevel();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Counts one bonus chest seen inside the generation scope (diagnostic for the wiring). */
    public static void noteBonusChest() {
        BONUS_CHESTS.incrementAndGet();
    }

    // ---------------------------------------------------------------------------------------
    // Diagnostics / test hooks
    // ---------------------------------------------------------------------------------------

    /**
     * One line for {@code /infinity perf loot} (lead wires it):
     * {@code loot: chestSwap=off(default) bonusOnly=minecraft:chests/spawn_bonus_chest
     * chance=0.050..0.250 kinds=1..2 pool=(not resolved) singleItem=off(default) share=500/1000
     * singleItemTable=infinity:chests/bonus_single_item singleItemPool=(not resolved) biomePlans=0
     * swaps=0 singleItems=0 bonusChests=0 genScopes=0}.
     *
     * <p>Diagnostics: {@code genScopes} counts {@code applyBiomeDecoration} entries seen while a
     * switch is on. With a switch on, a value of 0 after worldgen means the
     * {@code LootGenerationScopeMixin} is not registered and the feature silently does nothing. A
     * non-zero {@code genScopes} but {@code bonusChests=0} means the mixin reaches worldgen but never
     * sees the bonus chest table (the feature palette wiring changed). {@code biomePlans} counts the
     * biomes whose plan is cached; {@code singleItemTable} is the dynamic table a single-item chest
     * carries (M42-A; the item is rolled when the chest is opened, not now); {@code singleItemPool}
     * is the configured pool size (declared). {@code singleItems} counts only chests that were really
     * turned into single-item loot chests (the mixin calls {@link #noteSingleItem()} after it attached
     * the table + deterministic seed), never decisions that later fell back to the table swap.
     */
    public static String describe() {
        double[] chance = LootTuning.chanceRange();
        int[] kinds = LootTuning.kindsRange();
        boolean enabled = swapEnabled();
        boolean single = singleItemEnabled();
        LootTablePool.Pool pool = enabled ? pool() : null;
        SingleItemPool.Pool itemPool = single ? declaredItemPool() : null;
        return String.format(Locale.ROOT,
                "loot: chestSwap=%s bonusOnly=%s chance=%.3f..%.3f kinds=%d..%d pool=%s "
                        + "singleItem=%s share=%d/1000 singleItemTable=%s singleItemPool=%s "
                        + "biomePlans=%d swaps=%d singleItems=%d bonusChests=%d genScopes=%d",
                enabled ? "on" : "off(default)",
                BONUS_CHEST_TABLE.identifier(),
                chance[0], chance[1], kinds[0], kinds[1],
                pool == null ? "(not resolved)" : pool.tables().size() + " ids",
                single ? "on" : "off(default)",
                LootTuning.singleItemSharePermille(),
                SingleItemLootTable.TABLE_ID,
                itemPool == null ? "(not resolved)" : itemPool.size() + " ids",
                PLANS.size(), SWAPS.get(), SINGLE_ITEMS.get(), BONUS_CHESTS.get(),
                GENERATION_CALLS.get());
    }

    /** Drops every cache/counter (unit tests; a future {@code /infinity loot reset} could use it). */
    public static void resetCache() {
        PLANS.clear();
        LOGGED.clear();
        SINGLE_ITEM_BIOMES.clear();
        cachedPool = null;
        cachedPoolKey = null;
        cachedItemPool = null;
        cachedItemPoolKey = null;
        cachedDeclaredItemPool = null;
        cachedDeclaredItemPoolKey = null;
        SingleItemLootTable.resetCache();
        GENERATION.remove();
        SWAPS.set(0L);
        SINGLE_ITEMS.set(0L);
        BONUS_CHESTS.set(0L);
        GENERATION_CALLS.set(0L);
        ERROR_LOGGED.set(false);
    }

    /** The number of bonus chests whose table was swapped by this JVM (diagnostics/tests). */
    public static long swaps() {
        return SWAPS.get();
    }

    /**
     * The number of bonus chests turned into single-item <b>loot table</b> chests by this JVM
     * (M42-A: table + deterministic seed attached; the item is rolled when the chest is opened).
     */
    public static long singleItems() {
        return SINGLE_ITEMS.get();
    }

    /** The number of bonus chests seen inside the generation scope (diagnostics/tests). */
    public static long bonusChests() {
        return BONUS_CHESTS.get();
    }

    /** The number of biomes whose plan is cached (diagnostics/tests). */
    public static int plannedBiomes() {
        return PLANS.size();
    }

    /**
     * Logs one unexpected exception at WARN, then swallows it: a mixin must never crash worldgen.
     */
    public static void warnOnce(Throwable throwable) {
        if (ERROR_LOGGED.compareAndSet(false, true)) {
            try {
                LOG.log(System.Logger.Level.WARNING,
                        "[infinity] loot bonus chest rework failed; leaving chests untouched "
                                + "from now on", throwable);
            } catch (Throwable ignored) {
                // Nothing left to do: the guard's job is to not throw.
            }
        }
    }
}
