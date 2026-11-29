package net.jhjack.infinity.worldgen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import net.jhjack.infinity.worldgen.random.Seeds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings;
import org.jspecify.annotations.Nullable;

/**
 * 20w14's random <b>mob spawn table</b> for a generated biome ({@code _generated:<id>}), rebuilt for
 * 26.3 — plus the 26.3-only mobs the original could not know about.
 *
 * <h2>Original</h2>
 * {@code BiomeGenerator.GeneratedBiome} seeds {@code new Random(biomeId)} and, after
 * {@code Biome.random} and the carver stream, runs
 *
 * <pre>
 * Util.randomObjectStream(random, 32, Registry.ENTITY_TYPE).forEach(entitytype -&gt; {
 *     int min = random.nextInt(4);
 *     int max = min + random.nextInt(4);
 *     this.addSpawn(entitytype.getCategory(),
 *             new Biome.SpawnerData(entitytype, random.nextInt(20) + 1, min, max));
 * });
 * </pre>
 *
 * <p>{@code Util.randomObjectStream(random, n, registry)} is
 * {@code IntStream.range(0, random.nextInt(n)).mapToObj(k -&gt; registry.getRandom(random)).distinct()}.
 * It is interleaved: the {@code nextInt(32)} count comes first, then each element index
 * ({@code nextInt(106)}, the size of the 1.16 entity-type registry) is immediately followed by that
 * element's own {@code nextInt(4)} / {@code nextInt(4)} / {@code nextInt(20)} draws. Duplicate
 * indices are discarded <i>together with</i> their per-element draws. A biome therefore ends up with
 * 0–31 distinct entity types, each with weight 1–20 and group size 0–6.
 *
 * <h2>26.3 mapping</h2>
 * 26.3 has no {@code Biome#getMobSpawnSettings()}: the spawn table is the
 * {@code minecraft:gameplay/natural_mob_spawns} environment attribute
 * ({@code EnvironmentAttributes.NATURAL_MOB_SPAWNS}), resolved per block position by
 * {@code ChunkGenerator#getMobsAt}. {@code Biome.BiomeBuilder#mobSpawnSettings(settings)} does
 * exactly one thing — it writes that attribute with the {@code overlay} modifier — so the port
 * serialises the same attribute into the generated biome's NBT (see
 * {@link RandomBiomeFactory#toNbt(RandomBiomeFactory.BiomeSpec, MobSpawnSettings)}).
 *
 * <h2>Why a curated table instead of the 26.3 registry</h2>
 * The draw bound must stay {@code nextInt(106)}: {@link RandomStructureSelection} replays the same
 * prefix to reach the structure draw, and changing the bound changes {@link Random#nextInt(int)}'s
 * rejection sampling and therefore the stream. 26.3's entity registry has 161 entries (and no
 * {@code EntityType} constants any more), while the 1.16 registry had 106. A literal
 * {@code nextInt(161)} would not only desync the replay, it would also expose technical types
 * (arrows, minecarts, item frames, …) that can never spawn naturally. The port therefore maps each
 * of the 106 <i>original</i> indices through {@link #OLD_TO_MODERN}:
 *
 * <ul>
 *   <li>a 1.16 mob that still exists in 26.3 keeps its identity, so index 17 is
 *       {@code minecraft:elder_guardian}, index 34 is {@code minecraft:illusioner}, and a biome id
 *       that rolled one of them in 20w14 still rolls it here;</li>
 *   <li>a 1.16 entry that is not a naturally spawnable mob — bullets, vehicles, projectiles,
 *       {@code MISC} entities such as villagers and golems (in 1.16 <i>and</i> 26.3), and the two
 *       bosses ({@code ender_dragon}, {@code wither}) — maps to {@code null}. The original did add
 *       those to its spawn table, but {@code NaturalSpawner} only iterates real mob categories, so
 *       they never spawned; skipping them keeps the port's table equivalent while avoiding a
 *       dragon/wither spawner in a random dimension. The draws are still consumed, so the stream
 *       alignment is unaffected.</li>
 * </ul>
 *
 * <p>The resulting table has {@value #SPAWNABLE_TYPE_COUNT} live types out of the 106 original
 * indices: 1 ambient, 23 creature, 33 monster, 2 water creature and 4 water ambient. A biome draws
 * {@code nextInt(32)} original indices (0–31, mean 15.5), so it gets on average
 * {@code 15.5 × 63 ÷ 106 ≈ 9.2} live spawn entries. Empty base tables are legitimate and occur in
 * about 5.2% of biomes: {@code 1/32} for count 0, plus the all-null mappings (almost all of them
 * from the {@code n = 1} draw, where 43 of the 106 indices are dead).
 *
 * <h2>26.3 new mobs — the modern append (this revision)</h2>
 * The original bijection cannot reach a single mob that 1.16 did not have. 26.3 adds 20 naturally
 * spawnable mob types the base table can never draw, including {@code bogged}, {@code parched},
 * {@code camel_husk}, {@code zombie_nautilus}, {@code nautilus}, {@code happy_ghast},
 * {@code creaking}, {@code breeze}, {@code sulfur_cube}, {@code sniffer}, {@code armadillo},
 * {@code allay}, {@code frog}, {@code tadpole}, {@code goat}, {@code glow_squid} and
 * {@code axolotl}. {@link #spawnsFor(int)} therefore appends {@link #modernTypesFor(int)} — 1 to 3
 * new mobs per biome — <i>after</i> the replayed 20w14 entries:
 *
 * <ul>
 *   <li><b>The 106-draw stream is untouched.</b> The modern picks are a separate, pure stream keyed
 *       by {@link #modernSeed(int, int)} only. No {@code Random} of the 20w14 replay is advanced, so
 *       the structure draw ({@link RandomStructureSelection#draw(int)}) and the base table values
 *       stay bit-identical. The hand-replay test in {@code RandomSpawnerTest} pins this.</li>
 *   <li><b>Deterministic per biome id.</b> {@code modernSeed(oldId, slot)} is
 *       {@code Seeds.mix64(FNV-1a-64("MODERNMOB") + GOLDEN × (oldId + 1) + C2B2AE3D27D4EB4F ×
 *       (slot + 1))}: the tag the task calls {@code Seeds.mix64("MODERNMOB", oldBiomeId, slot)}.
 *       {@link Seeds} has no string overload and is shared with the decoration streams, so the tag
 *       is folded in here instead of changing that class.</li>
 *   <li><b>1–3 mobs, weight 1–20, group 1–4.</b> {@code count = 1 + floorMod(seed(oldId, 0), 3)};
 *       pick {@code i} indexes the pool at {@code floorMod(seed(oldId, 1+i), poolSize)} (linear
 *       probe to the next free pool entry if the base table or an earlier modern pick already has
 *       it); {@code weight = 1 + floorMod(seed(oldId, 4+i), 20)};
 *       {@code count = UniformInt.of(1, 1 + floorMod(seed(oldId, 7+i), 4))} — the minimum is
 *       always 1, so a spawner can never ask for zero entities.</li>
 *   <li><b>Pool.</b> {@link #MODERN_CANDIDATES} is the declared 1.17+ candidate list;
 *       {@link #modernSpawnableIds()} is the effective pool: registry-backed
 *       ({@link BuiltInRegistries#ENTITY_TYPE}), no {@code MISC}, no boss
 *       ({@link #MODERN_BOSS_IDS}), no vehicle/projectile (they are {@code MISC} anyway). Two
 *       important consequences are documented at those constants: {@code copper_golem} is
 *       {@code MISC} in 26.3 and is therefore filtered out, and a {@code MISC} type must never be
 *       fed to {@code MobSpawnSettings.Builder#addSpawn} because
 *       {@code MobSpawnSettings.SpawnerData}'s constructor silently rewrites it to a pig.</li>
 *   <li><b>Switch.</b> {@value #MODERN_ENTITIES_PROPERTY} (system property, default {@code true})
 *       disables the append without touching the base table. The config class
 *       {@code InfinityConfig} is deliberately not involved — the task only allows this file, and a
 *       live system property can be flipped per server run.</li>
 * </ul>
 *
 * <p>Known limits: biome <i>definitions</i> are part of the level's registries, so a save that
 * already materialised {@code _generated} biomes keeps its old (base-only) tables until the biome is
 * re-registered; the modern entries only reach newly registered biomes. Several of the new mobs
 * (axolotl, nautilus, glow_squid, frog, tadpole) have their own placement rules
 * (water/lava/light/structure), so their table entry does not guarantee a visible spawn; and a
 * 1–3 entry append with weights 1–20 is a low-probability event per spawn cycle, not a guarantee for
 * every dimension every session. See {@code docs/research/64-modern-mobs.md}.
 *
 * <h2>M39: zombie nautilus fix</h2>
 *
 * <p>{@code minecraft:zombie_nautilus} is no longer part of the default append. It is a
 * {@code MONSTER} without a {@code SpawnPlacements} entry, so 26.3 treats it as
 * {@code NO_RESTRICTIONS}: once a biome's spawn table lists it, it may spawn on any block, in water
 * or on land, without a light check. Two mod paths put it there — this pool, and the
 * {@code nautilus -> zombie_nautilus} {@code entity_replace} group of
 * {@code data/infinity/mob_variants.json} — and both are now opt-in
 * ({@code randomMobs.zombieNautilus} / {@code randomMobs.zombieNautilusVariant}, both {@code false}).
 * The vanilla {@code Drowned} jockey path is untouched, which is the only vanilla source of the mob.
 *
 * <h2>API note</h2>
 * {@code MobSpawnSettings.Builder#addSpawn(EntityType, MobCategory, int, IntProvider)} is
 * {@code @Deprecated} in 26.3. The port uses the supported
 * {@code addSpawn(EntityType, int weight, IntProvider count)} overload, which derives the category
 * from the entity type — byte-for-byte the same table, without a deprecation warning.
 */
public final class RandomSpawnerFactory {

    /** {@code Registry.ENTITY_TYPE} size in 1.16 — the bound of the entity-index draw, on purpose. */
    public static final int ENTITY_TYPE_COUNT = 106;

    /** {@code Util.randomObjectStream(random, 32, …)} draws {@code nextInt(32)} times. */
    private static final int SPAWNER_COUNT_BOUND = 32;
    /** {@code nextInt(4)} for the minimum group size and again for the maximum delta. */
    private static final int COUNT_BOUND = 4;
    /** {@code nextInt(20) + 1} for the weight. */
    private static final int WEIGHT_BOUND = 20;

    /** Number of non-null entries in {@link #OLD_TO_MODERN}. */
    public static final int SPAWNABLE_TYPE_COUNT = 63;

    // ---------------------------------------------------------------------------------------
    // Modern (1.17+) mob append — constants
    // ---------------------------------------------------------------------------------------

    /**
     * System property that turns the 26.3 modern-mob append off: {@code -Dinfinity.randomMobs
     * .modernEntities=false}. Read on every {@link #spawnsFor(int)} call (a property read is much
     * cheaper than building the table), default {@code true}.
     *
     * <p>Deliberately not an {@code InfinityConfig} key: the config file lives behind a different
     * owner and this feature is allowed to touch only this class. Unlike a config reload, the
     * property must be set on the JVM command line (or before the first call) to apply.
     */
    public static final String MODERN_ENTITIES_PROPERTY = "infinity.randomMobs.modernEntities";

    /** The tag the modern stream is keyed by — see {@link #modernSeed(int, int)}. */
    public static final String MODERN_TAG = "MODERNMOB";

    /** {@link #modernTypesFor(int)} appends this many mobs, inclusive: 1–3. */
    public static final int MODERN_COUNT_MIN = 1;
    /** Upper bound of the appended mob count (inclusive). */
    public static final int MODERN_COUNT_MAX = 3;
    /** Modern spawn weight range: {@code 1 + nextInt(20)} = 1–20, same as the 20w14 weight. */
    public static final int MODERN_WEIGHT_MAX = 20;
    /** Modern group size: {@code UniformInt.of(1, 1 + nextInt(4))} = 1–4, never zero. */
    public static final int MODERN_GROUP_MAX = 4;

    /** Slot of the 1–3 count draw inside {@link #modernSeed(int, int)}. */
    private static final int SLOT_COUNT = 0;
    /** Slot of the first pick draw; picks 0–2 use slots 1–3. */
    private static final int SLOT_PICK_BASE = 1;
    /** Slot of the first weight draw; picks 0–2 use slots 4–6. */
    private static final int SLOT_WEIGHT_BASE = 4;
    /** Slot of the first group-size draw; picks 0–2 use slots 7–9. */
    private static final int SLOT_GROUP_BASE = 7;

    /** SplitMix64's golden gamma — same constant the decoration/seed streams use. */
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;
    /** The second SplitMix64-derived constant of the seed mix (adjacent slots do not correlate). */
    private static final long SLOT_GAMMA = 0xC2B2AE3D27D4EB4FL;

    /**
     * The declared <b>1.17+ candidate pool</b> (26.3 ids, alphabetical).
     *
     * <p>This is the list the requirement calls the "candidate pool": it <i>contains</i> every new
     * mob the append is asked to cover, including {@code minecraft:copper_golem}. The
     * <b>effective</b> pool is {@link #modernSpawnableIds()}, which filters this list through the
     * 26.3 registry and the exclusion rules; today that filter drops exactly one entry:
     *
     * <ul>
     *   <li>{@code minecraft:copper_golem} — 26.3 registers it as {@link MobCategory#MISC}
     *       (copper golems are built by the player, like {@code iron_golem} / {@code snow_golem}),
     *       so it can never spawn naturally. Feeding it to the spawn table would also be wrong on a
     *       second count: {@code MobSpawnSettings.SpawnerData}'s constructor rewrites a {@code MISC}
     *       type to {@code EntityTypes.PIG}, so the codec round-trip would silently produce a pig
     *       spawner. Since it is declared here, a test can pin both facts.</li>
     * </ul>
     *
     * <p><b>M39: {@code minecraft:zombie_nautilus} was removed from this list.</b> It is a
     * {@link MobCategory#MONSTER} with no {@code SpawnPlacements} entry, i.e. it may spawn at any
     * position (no water, no light requirement) once it is in a biome's spawn table; the user
     * reported "zombie nautilus everywhere" in the random dimensions. Removed from the declared pool
     * <i>and</i> from the effective pool by default; {@code randomMobs.zombieNautilus=true} adds it
     * back through {@link #modernPoolIds()} (opt-in for players who want it). The vanilla
     * {@code Drowned}-jockey path is untouched (rare, vanilla behaviour).
     *
     * <p>Also absent: water-only mobs ({@code WATER_CREATURE}, {@code AXOLOTLS},
     * {@code UNDERGROUND_WATER_CREATURE}) are gated behind
     * {@code randomMobs.waterModernEntities=false} by default: a random dimension has no
     * ocean-biome metadata, so nautilus/axolotl/glow squid would otherwise spawn on dry land. They
     * stay in this declared list (the requirement's "candidate pool") and return when the switch is
     * on.
     *
     * <p>Deliberately absent (and rejected defensively by {@link #MODERN_BOSS_IDS} if ever added):
     * {@code ender_dragon}, {@code wither}, {@code warden} — boss-class entities. Also absent:
     * every {@code MISC} entity (projectiles, vehicles, displays, {@code marker},
     * {@code ominous_item_spawner}) and {@code piglin_brute}, which is a 1.16.2 mob rather than a
     * 1.17+ one (the base 106-index table targets 1.16.0).
     */
    private static final List<String> MODERN_CANDIDATES = List.of(
            "minecraft:allay",             // 1.19  CREATURE
            "minecraft:armadillo",         // 1.20.5 CREATURE
            "minecraft:axolotl",           // 1.17  AXOLOTLS (water-only, opt-in)
            "minecraft:bogged",            // 1.21  MONSTER
            "minecraft:breeze",            // 1.21  MONSTER
            "minecraft:camel",             // 1.20  CREATURE
            "minecraft:camel_husk",        // 26.x  MONSTER
            "minecraft:copper_golem",      // 26.x  MISC in 26.3 — filtered out, see above
            "minecraft:creaking",          // 1.21.4 MONSTER
            "minecraft:frog",              // 1.19  CREATURE
            "minecraft:glow_squid",        // 1.17  UNDERGROUND_WATER_CREATURE (water-only, opt-in)
            "minecraft:goat",              // 1.17  CREATURE
            "minecraft:happy_ghast",       // 1.21.6 CREATURE
            "minecraft:nautilus",          // 26.x  WATER_CREATURE (water-only, opt-in)
            "minecraft:parched",           // 26.x  MONSTER
            "minecraft:sniffer",           // 1.20  CREATURE
            "minecraft:sulfur_cube",       // 26.x  MONSTER
            "minecraft:tadpole");          // 1.19  CREATURE

    /**
     * M39: the zombie nautilus id, declared separately because it is opt-in
     * ({@code randomMobs.zombieNautilus=false} by default) rather than part of the base pool.
     */
    public static final String ZOMBIE_NAUTILUS_ID = "minecraft:zombie_nautilus";

    /**
     * Boss-class ids the modern pool must never draw, even if somebody adds one to
     * {@link #MODERN_CANDIDATES} by mistake. None of them is a 1.17+ mob, so this is a guard rather
     * than a filter that removes a declared entry.
     */
    private static final Set<String> MODERN_BOSS_IDS = Set.of(
            "minecraft:ender_dragon",
            "minecraft:wither",
            "minecraft:warden");

    /** FNV-1a 64 of {@link #MODERN_TAG}; computed once, pure and stable across JVMs. */
    private static final long MODERN_TAG_SALT = fnv1a64(MODERN_TAG);

    /**
     * The 1.16 entity-type index → 26.3 entity id table, in 1.16 {@code Registry.ENTITY_TYPE}
     * registration order.
     *
     * <p>{@code null} means "the original index exists but is not a naturally spawnable 26.3 mob";
     * see the class javadoc. The table is deliberately an array with {@code null}s: the index is the
     * RNG value, so it cannot be compacted without changing which biome gets which mob.
     *
     * <p>Every non-null id is resolved through {@link BuiltInRegistries#ENTITY_TYPE} at use time, so
     * this class never touches a registry during static initialisation (unit tests may load it
     * before {@code Bootstrap.bootStrap()}).
     */
    private static final String[] OLD_TO_MODERN = {
        null,                          //   0  area_effect_cloud
        null,                          //   1  armor_stand
        null,                          //   2  arrow
        "minecraft:bat",               //   3  bat
        "minecraft:bee",               //   4  bee
        "minecraft:blaze",             //   5  blaze
        null,                          //   6  boat
        "minecraft:cat",               //   7  cat
        "minecraft:cave_spider",       //   8  cave_spider
        "minecraft:chicken",           //   9  chicken
        "minecraft:cod",               //  10  cod
        "minecraft:cow",               //  11  cow
        "minecraft:creeper",           //  12  creeper
        "minecraft:donkey",            //  13  donkey
        "minecraft:dolphin",           //  14  dolphin
        null,                          //  15  dragon_fireball
        "minecraft:drowned",           //  16  drowned
        "minecraft:elder_guardian",    //  17  elder_guardian
        null,                          //  18  end_crystal
        null,                          //  19  ender_dragon (boss — never a natural spawn)
        "minecraft:enderman",          //  20  enderman
        "minecraft:endermite",         //  21  endermite
        null,                          //  22  evoker_fangs
        "minecraft:evoker",            //  23  evoker
        null,                          //  24  experience_orb
        null,                          //  25  eye_of_ender
        null,                          //  26  falling_block
        null,                          //  27  firework_rocket
        "minecraft:fox",               //  28  fox
        "minecraft:ghast",             //  29  ghast
        "minecraft:giant",             //  30  giant
        "minecraft:guardian",          //  31  guardian
        "minecraft:horse",             //  32  horse
        "minecraft:husk",              //  33  husk
        "minecraft:illusioner",        //  34  illusioner
        null,                          //  35  item
        null,                          //  36  item_frame
        null,                          //  37  fireball
        null,                          //  38  leash_knot
        "minecraft:llama",             //  39  llama
        null,                          //  40  llama_spit
        "minecraft:magma_cube",        //  41  magma_cube
        null,                          //  42  minecart
        null,                          //  43  chest_minecart
        null,                          //  44  command_block_minecart
        null,                          //  45  furnace_minecart
        null,                          //  46  hopper_minecart
        null,                          //  47  spawner_minecart
        null,                          //  48  tnt_minecart
        "minecraft:mule",              //  49  mule
        "minecraft:mooshroom",         //  50  mooshroom
        "minecraft:ocelot",            //  51  ocelot
        null,                          //  52  painting
        "minecraft:panda",             //  53  panda
        "minecraft:parrot",            //  54  parrot
        "minecraft:pig",               //  55  pig
        "minecraft:pufferfish",        //  56  pufferfish
        "minecraft:zombified_piglin",  //  57  zombified_piglin
        "minecraft:polar_bear",        //  58  polar_bear
        null,                          //  59  tnt
        "minecraft:rabbit",            //  60  rabbit
        "minecraft:salmon",            //  61  salmon
        "minecraft:sheep",             //  62  sheep
        "minecraft:shulker",           //  63  shulker
        null,                          //  64  shulker_bullet
        "minecraft:silverfish",        //  65  silverfish
        "minecraft:skeleton",          //  66  skeleton
        "minecraft:skeleton_horse",    //  67  skeleton_horse
        "minecraft:slime",             //  68  slime
        null,                          //  69  small_fireball
        null,                          //  70  snow_golem (MISC in 1.16 and 26.3)
        null,                          //  71  snowball
        null,                          //  72  spectral_arrow
        "minecraft:spider",            //  73  spider
        "minecraft:squid",             //  74  squid
        "minecraft:stray",             //  75  stray
        "minecraft:trader_llama",      //  76  trader_llama
        "minecraft:tropical_fish",     //  77  tropical_fish
        "minecraft:turtle",            //  78  turtle
        null,                          //  79  egg
        null,                          //  80  ender_pearl
        null,                          //  81  experience_bottle
        null,                          //  82  potion
        null,                          //  83  trident
        "minecraft:vex",               //  84  vex
        null,                          //  85  villager (MISC in 1.16 and 26.3)
        null,                          //  86  iron_golem (MISC in 1.16 and 26.3)
        "minecraft:vindicator",        //  87  vindicator
        "minecraft:pillager",          //  88  pillager
        "minecraft:wandering_trader",  //  89  wandering_trader
        "minecraft:witch",             //  90  witch
        null,                          //  91  wither (boss — never a natural spawn)
        "minecraft:wither_skeleton",   //  92  wither_skeleton
        null,                          //  93  wither_skull
        "minecraft:wolf",              //  94  wolf
        "minecraft:zombie",            //  95  zombie
        "minecraft:zombie_horse",      //  96  zombie_horse
        "minecraft:zombie_villager",   //  97  zombie_villager
        "minecraft:phantom",           //  98  phantom
        "minecraft:ravager",           //  99  ravager
        "minecraft:hoglin",            // 100  hoglin
        "minecraft:piglin",            // 101  piglin
        "minecraft:strider",           // 102  strider
        null,                          // 103  lightning_bolt
        null,                          // 104  player
        null                           // 105  fishing_bobber
    };

    private RandomSpawnerFactory() {}

    /**
     * One appended 26.3-new-mob spawn entry, as drawn by {@link #modernTypesFor(int)}.
     *
     * @param entityId          26.3 entity id ({@code minecraft:<path>})
     * @param weight            spawn weight, {@code 1..20}
     * @param minCount          inclusive minimum group size — always {@code 1}
     * @param maxCountInclusive inclusive maximum group size, {@code 1..4}
     */
    public record ModernSpawn(String entityId, int weight, int minCount, int maxCountInclusive) {

        public ModernSpawn {
            Objects.requireNonNull(entityId, "entityId");
            if (weight < 1 || weight > MODERN_WEIGHT_MAX) {
                throw new IllegalArgumentException("weight outside 1.." + MODERN_WEIGHT_MAX + ": " + weight);
            }
            if (minCount < 1 || maxCountInclusive < minCount || maxCountInclusive > MODERN_GROUP_MAX) {
                throw new IllegalArgumentException(
                        "group size outside 1.." + MODERN_GROUP_MAX + " or max < min: "
                                + minCount + ".." + maxCountInclusive);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Modern (1.17+) mob append — public API
    // ---------------------------------------------------------------------------------------

    /**
     * Whether the modern append is enabled for {@link #spawnsFor(int)}.
     *
     * <p>{@value #MODERN_ENTITIES_PROPERTY} is read live on every call; the default when the
     * property is absent is {@code true}, and only the literal {@code false} (case-insensitive,
     * surrounding blanks ignored) disables it. Anything else — including a typo — keeps the default
     * on, so a malformed command line cannot silently remove the feature.
     */
    public static boolean modernEntitiesEnabled() {
        String value = System.getProperty(MODERN_ENTITIES_PROPERTY);
        return value == null || !"false".equalsIgnoreCase(value.trim());
    }

    /**
     * The declared <b>1.17+ candidate pool</b>, including the opt-in zombie nautilus when
     * {@code randomMobs.zombieNautilus=true}.
     *
     * <p>Includes {@code minecraft:copper_golem} even though {@link #modernSpawnableIds()} filters
     * it out: the declaration is the requirement's "candidate pool", the effective pool is what the
     * draw uses. The zombie nautilus is appended (not part of the base list) so the default pool
     * order — and therefore every biome's picks — reads unchanged from the pre-M39 code.
     */
    public static List<String> modernCandidateIds() {
        if (!ContentTuning.zombieNautilus()) {
            return MODERN_CANDIDATES;
        }
        List<String> withZombie = new ArrayList<>(MODERN_CANDIDATES.size() + 1);
        withZombie.addAll(MODERN_CANDIDATES);
        withZombie.add(ZOMBIE_NAUTILUS_ID);
        return List.copyOf(withZombie);
    }

    /**
     * The effective modern pool: {@link #modernCandidateIds()} filtered through the 26.3 registry and
     * the exclusion rules ({@code MISC}, bosses, water-only mobs while
     * {@code randomMobs.waterModernEntities=false}, and ids that this 26.3 build does not register).
     *
     * <p>Computed on demand, deliberately not cached: the built-in registries are populated by
     * {@code Bootstrap.bootStrap()}, and a cache filled before that point would pin an empty
     * registry for the whole JVM (the same reason
     * {@link RandomBiomeFactory#toNbt(RandomBiomeFactory.BiomeSpec, MobSpawnSettings)} rebuilds its
     * {@code ops}). Nineteen map lookups per biome construction is noise next to the NBT encode.
     *
     * <p>Before {@code Bootstrap.bootStrap()} this returns an empty list — a bare JVM has no entity
     * registry to filter against. The server and the client always bootstrap first, so this only
     * affects ad-hoc tooling.
     */
    public static List<String> modernSpawnableIds() {
        List<String> candidates = modernCandidateIds();
        List<String> live = new ArrayList<>(candidates.size());
        for (String id : candidates) {
            if (isModernSpawnable(id)) {
                live.add(id);
            }
        }
        return List.copyOf(live);
    }

    /**
     * Whether one id may be appended to a generated biome's spawn table: registered in this 26.3,
     * not {@code MISC}, not boss-class, not water-only while {@code randomMobs.waterModernEntities}
     * is off, and not the opt-in zombie nautilus while {@code randomMobs.zombieNautilus} is off.
     *
     * <p>Exposed for tests and diagnostics. {@code copper_golem} is the interesting case:
     * registered, but {@code MISC} in 26.3, so {@code false}. A {@code MISC} type must never reach
     * {@code MobSpawnSettings.Builder#addSpawn}: {@code SpawnerData}'s constructor silently maps it
     * to a pig.
     */
    public static boolean isModernSpawnable(String entityId) {
        Objects.requireNonNull(entityId, "entityId");
        if (MODERN_BOSS_IDS.contains(entityId)) {
            return false;
        }
        if (ZOMBIE_NAUTILUS_ID.equals(entityId) && !ContentTuning.zombieNautilus()) {
            return false;
        }
        EntityType<?> type = registeredEntity(entityId);
        if (type == null || type.getCategory() == MobCategory.MISC) {
            return false;
        }
        if (!ContentTuning.waterModernEntities() && isWaterOnly(type.getCategory())) {
            return false;
        }
        return true;
    }

    /**
     * The water-only categories of 26.3: a mob of these categories cannot survive on dry land, and a
     * random dimension has no biome metadata that says whether a biome "is water".
     */
    public static boolean isWaterOnly(MobCategory category) {
        return category == MobCategory.WATER_CREATURE
                || category == MobCategory.AXOLOTLS
                || category == MobCategory.UNDERGROUND_WATER_CREATURE;
    }

    /**
     * The modern stream seed: {@code Seeds.mix64("MODERNMOB", oldBiomeId, slot)} written out.
     *
     * <pre>
     * modernSeed(oldId, slot) = Seeds.mix64(
     *     FNV1a64("MODERNMOB") + 0x9E3779B97F4A7C15 × (oldId + 1) + 0xC2B2AE3D27D4EB4F × (slot + 1))
     * </pre>
     *
     * <p>The tag is folded in with FNV-1a 64 (fully specified, stable across JVMs) because
     * {@link Seeds#mix64(long)} takes a long and {@link Seeds} is shared with the decoration streams
     * and must not change. {@link Seeds#mix64(long)} is SplitMix64's finaliser, so adjacent biome ids
     * and slots do not produce correlated streams.
     *
     * <p>Slots: {@code 0} = count, {@code 1..3} = picks, {@code 4..6} = weights, {@code 7..9} =
     * group sizes.
     */
    public static long modernSeed(int oldBiomeId, int slot) {
        return Seeds.mix64(MODERN_TAG_SALT
                + GOLDEN * (oldBiomeId + 1L)
                + SLOT_GAMMA * (slot + 1L));
    }

    /**
     * The 1–3 modern spawn entries of biome {@code oldBiomeId}, from the effective pool.
     *
     * <p>Pure: same id → same list, on client and server, across sessions. Never touches the 20w14
     * stream. Requires the 26.3 entity registry (see {@link #modernSpawnableIds()}); before
     * bootstrap it is empty.
     */
    public static List<ModernSpawn> modernTypesFor(int oldBiomeId) {
        return modernTypesFor(oldBiomeId, true, Set.of());
    }

    /**
     * {@link #modernTypesFor(int)} with an explicit switch, for tests and for callers that already
     * know the configured value.
     *
     * @param enabled {@code false} returns an empty list — the modern append is off
     */
    public static List<ModernSpawn> modernTypesFor(int oldBiomeId, boolean enabled) {
        return modernTypesFor(oldBiomeId, enabled, Set.of());
    }

    /**
     * {@link #modernTypesFor(int, boolean)} plus ids that must not be drawn.
     *
     * <p>{@link #spawnsFor(int)} passes the ids of the replayed 20w14 table: the two pools are
     * disjoint by construction today (1.16 vs 1.17+ ids), but if a future table ever overlaps, the
     * pick skips the duplicate and probes the next pool entry instead of adding the same entity
     * twice. The probe is deterministic (index + 1 modulo the pool size), so the result stays a pure
     * function of {@code (oldBiomeId, enabled, excluded)}.
     *
     * <p>M39: the count range is {@code randomMobs.modernTypesCount.min/max} (defaults
     * {@value #MODERN_COUNT_MIN}/{@value #MODERN_COUNT_MAX}, i.e. the pre-M39 constants); a value of
     * {@code 0} for both disables the append without touching the 20w14 base table. The pool is
     * {@link #modernSpawnableIds()}, which excludes zombie_nautilus and the water-only mobs by
     * default.
     *
     * @param excluded entity ids already present in the table; never returned
     * @return 1–3 entries, unless the whole pool is excluded (then fewer, possibly empty)
     */
    public static List<ModernSpawn> modernTypesFor(int oldBiomeId, boolean enabled,
                                                  Set<String> excluded) {
        Objects.requireNonNull(excluded, "excluded");
        if (!enabled) {
            return List.of();
        }
        List<String> pool = modernSpawnableIds();
        if (pool.isEmpty()) {
            return List.of();
        }
        int[] countRange = ContentTuning.modernTypesCount();
        int count = countRange[0]
                + (int) Math.floorMod(modernSeed(oldBiomeId, SLOT_COUNT),
                        (long) (countRange[1] - countRange[0] + 1));
        Set<String> taken = new HashSet<>(excluded);
        List<ModernSpawn> result = new ArrayList<>(count);
        for (int pick = 0; pick < count; pick++) {
            int index = (int) Math.floorMod(modernSeed(oldBiomeId, SLOT_PICK_BASE + pick),
                    (long) pool.size());
            String id = pool.get(index);
            for (int probe = 0; probe < pool.size() && taken.contains(id); probe++) {
                index = (index + 1) % pool.size();
                id = pool.get(index);
            }
            if (taken.contains(id)) {
                continue;   // the whole pool is excluded — cannot happen for the 20w14 base table
            }
            taken.add(id);
            int weight = 1 + (int) Math.floorMod(modernSeed(oldBiomeId, SLOT_WEIGHT_BASE + pick),
                    (long) MODERN_WEIGHT_MAX);
            int maxCount = 1 + (int) Math.floorMod(modernSeed(oldBiomeId, SLOT_GROUP_BASE + pick),
                    (long) MODERN_GROUP_MAX);
            result.add(new ModernSpawn(id, weight, 1, maxCount));
        }
        return List.copyOf(result);
    }

    /**
     * The modern append formula as one line, for the report and for diagnostics.
     *
     * <p>Kept in sync with {@link #modernTypesFor(int)} by construction — the tests pin the pieces.
     */
    public static String modernFormula() {
        return "count=1+floorMod(Seeds.mix64(fnv1a64(\"" + MODERN_TAG
                + "\")+0x9E3779B97F4A7C15*(oldId+1)+0xC2B2AE3D27D4EB4F*(slot+1)),3)"
                + "; pick_i=floorMod(seed(oldId,1+i),poolSize) (linear probe on duplicate)"
                + "; weight_i=1+floorMod(seed(oldId,4+i),20)"
                + "; group_i=UniformInt.of(1,1+floorMod(seed(oldId,7+i),4))";
    }

    // ---------------------------------------------------------------------------------------
    // Spawn table
    // ---------------------------------------------------------------------------------------

    /**
     * The deterministic spawn table of the generated biome with 1.16 id {@code oldBiomeId}.
     *
     * <p>Replays {@code new Random(oldBiomeId)} exactly as 20w14 did: the biome/climate/effect
     * prefix ({@link RandomBiomeFactory#drawPrefix}), the 0–3 carvers, then the
     * {@code nextInt(32)} spawner stream. The same prefix is what
     * {@link RandomStructureSelection#draw(int)} consumes, so both classes stay on one shared
     * definition of the stream.
     *
     * <p>Then appends {@link #modernTypesFor(int)} when
     * {@value #MODERN_ENTITIES_PROPERTY} is not {@code false}: 1–3 26.3-new mobs per biome, appended
     * at the end of their categories' lists, with duplicate ids skipped. The appended stream is
     * independent of the replayed one, so the base table is unchanged.
     *
     * @param oldBiomeId the numeric 1.16 biome id (also the seed of the biome's random content)
     * @return the spawn table; {@link MobSpawnSettings#getMobsToSpawn} is empty for every category
     *         only when the base table drew no live entry <i>and</i> the modern append is off
     */
    public static MobSpawnSettings spawnsFor(int oldBiomeId) {
        return spawnsFor(oldBiomeId, modernEntitiesEnabled());
    }

    /**
     * {@link #spawnsFor(int)} with an explicit switch instead of {@link #modernEntitiesEnabled()}.
     *
     * <p>{@code modernEntities == false} reproduces the pre-append table exactly (this is what the
     * tests compare against the hand replay and what an operator gets from
     * {@code -Dinfinity.randomMobs.modernEntities=false}), so the base 20w14 behaviour stays
     * verifiable in isolation.
     *
     * @param modernEntities whether the 26.3-new-mob append is applied
     */
    public static MobSpawnSettings spawnsFor(int oldBiomeId, boolean modernEntities) {
        Random random = new Random(oldBiomeId);
        RandomBiomeFactory.drawPrefix(random);
        RandomStructureSelection.replayCarvers(random);
        List<RandomStructureSelection.SpawnerDraw> draws =
                RandomStructureSelection.replaySpawners(random);
        if (draws.isEmpty() && !modernEntities) {
            return MobSpawnSettings.EMPTY;
        }
        MobSpawnSettings.Builder builder = new MobSpawnSettings.Builder();
        Set<String> used = new LinkedHashSet<>();
        for (RandomStructureSelection.SpawnerDraw draw : draws) {
            EntityType<?> type = entityType(draw.entityTypeIndex());
            if (type == null) {
                continue;   // 1.16 technical/MISC entry: no 26.3 spawner, see the class javadoc
            }
            // The category is derived from the type; the 4-arg overload is deprecated in 26.3.
            builder.addSpawn(type, draw.weight(),
                    UniformInt.of(draw.minCount(), draw.maxCountInclusive()));
            used.add(OLD_TO_MODERN[draw.entityTypeIndex()]);
        }
        if (modernEntities) {
            for (ModernSpawn spawn : modernTypesFor(oldBiomeId, true, used)) {
                EntityType<?> type = registeredEntity(spawn.entityId());
                if (type == null || type.getCategory() == MobCategory.MISC) {
                    continue;   // defensive: the pool filters both, but never feed MISC to addSpawn
                }
                builder.addSpawn(type, spawn.weight(),
                        UniformInt.of(spawn.minCount(), spawn.maxCountInclusive()));
                used.add(spawn.entityId());
            }
        }
        return builder.build();
    }

    /**
     * The non-null entries of {@link #OLD_TO_MODERN}, in 1.16 index order.
     *
     * <p>Used by tests and diagnostics to pin the curated pool (it must contain, among others,
     * {@code minecraft:illusioner} and {@code minecraft:elder_guardian}). The list is computed on
     * demand; no registry access happens here.
     */
    public static List<String> spawnableIds() {
        List<String> ids = new ArrayList<>(SPAWNABLE_TYPE_COUNT);
        for (String id : OLD_TO_MODERN) {
            if (id != null) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    /**
     * The 26.3 id for a 1.16 entity-type index, or {@code null} when the original entry is not a
     * naturally spawnable mob.
     *
     * <p>Exposed for tests and diagnostics: {@code modernId(17)} is
     * {@code minecraft:elder_guardian} and {@code modernId(34)} is {@code minecraft:illusioner},
     * which is exactly the 1.16 index space {@link RandomStructureSelection#replaySpawners} draws
     * from.
     *
     * @throws IndexOutOfBoundsException when the index is outside {@code 0..105}
     */
    public static @Nullable String modernId(int oldEntityTypeIndex) {
        return OLD_TO_MODERN[oldEntityTypeIndex];
    }

    // ---------------------------------------------------------------------------------------
    // Registry helpers
    // ---------------------------------------------------------------------------------------

    /** Resolves a 1.16 index through the 26.3 entity-type registry, or {@code null} when absent. */
    private static @Nullable EntityType<?> entityType(int oldEntityTypeIndex) {
        String id = OLD_TO_MODERN[oldEntityTypeIndex];
        return id == null ? null : registeredEntity(id);
    }

    /**
     * Resolves a 26.3 entity id, or {@code null} when this registry does not have it.
     *
     * <p>{@link BuiltInRegistries#ENTITY_TYPE} is a {@code DefaultedRegistry} whose default is
     * {@code minecraft:pig}: {@code getValue} answers <i>pig</i> for an unknown id instead of
     * {@code null}. The existence check therefore has to be {@code containsKey} — without it a typo
     * in a pool id would silently add a pig spawner.
     *
     * <p>Filters on the registry like every other registry use in this class; before
     * {@code Bootstrap.bootStrap()} the registry is empty and this returns {@code null}. A malformed
     * id is treated the same way as a missing one rather than throwing.
     */
    private static @Nullable EntityType<?> registeredEntity(String entityId) {
        try {
            Identifier key = Identifier.parse(entityId);
            if (!BuiltInRegistries.ENTITY_TYPE.containsKey(key)) {
                return null;
            }
            return BuiltInRegistries.ENTITY_TYPE.getValue(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** FNV-1a 64 of a tag string: stable, fully specified, and free of {@code String#hashCode}. */
    private static long fnv1a64(String tag) {
        long hash = 0xCBF29CE484222325L;
        for (int i = 0; i < tag.length(); i++) {
            hash ^= tag.charAt(i);
            hash *= 0x100000001B3L;
        }
        return hash;
    }
}
