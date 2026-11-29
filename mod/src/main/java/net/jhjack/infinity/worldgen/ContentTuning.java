package net.jhjack.infinity.worldgen;

import net.jhjack.infinity.config.TuningSupport;

/**
 * The M39 content keys: decorative random-block replacement (basalt pillars / coral) and the
 * zombie-nautilus spawn controls.
 *
 * <p>Owner: content-dev. Every key is registered through {@link TuningSupport#define} in the static
 * block below, so the first read appends the option (with its comment) to
 * {@code config/infinity.properties}. {@link TuningSupport} memoises each value, so reading a key
 * from a worldgen path is a map lookup, never file I/O.
 *
 * <h2>Why the defaults are a behaviour change</h2>
 *
 * <p>The user clarified on 2026-11-24 that the decorative "basalt / coral" features are <b>not a
 * bug</b>: the random dimensions currently grow the vanilla basalt-pillar / coral shapes out of the
 * vanilla blocks, and the goal is that they <i>usually</i> grow them out of random blocks instead
 * (one random material for the whole feature / a different block per block / a 16-colour dyed block
 * such as concrete powder). All decorative defaults below are therefore "replacement on, high
 * probability", and the values are deterministic per dimension/palette draw — see
 * {@code RandomPaletteProvider}.
 *
 * <p>The zombie-nautilus defaults are the opposite change: it disappeared from the random dimensions
 * (the user reported it spawning "everywhere"), so the spawner append is opt-in ({@code false}) and
 * the vanilla {@code Drowned}-jockey path stays untouched.
 *
 * <h2>Keys</h2>
 *
 * <table border="1">
 *   <tr><th>key</th><th>default</th><th>meaning</th></tr>
 *   <tr><td>{@value #BASALT_RANDOM}</td><td>{@code true}</td>
 *       <td>rebuild the two vanilla basalt features with a random-block provider</td></tr>
 *   <tr><td>{@value #BASALT_MODE}</td><td>{@code single}</td>
 *       <td>{@code single} = one random block per feature; {@code multi} = per block;
 *       {@code dyed} = one 16-colour family, colour per block</td></tr>
 *   <tr><td>{@value #RANDOM_CHANCE}</td><td>{@code 0.8}</td>
 *       <td>probability that a basalt block is replaced (the rest stays vanilla basalt)</td></tr>
 *   <tr><td>{@value #POOL_SIZE}</td><td>{@code 8}</td>
 *       <td>how many random blocks a dimension/palette draw picks from the safe pool</td></tr>
 *   <tr><td>{@value #DYED_CHANCE}</td><td>{@code 0.25}</td>
 *       <td>in {@code single}/{@code multi}: share of the replacements that come from one of the
 *       16-colour {@code ColoredBlocks} families instead of the plain pool</td></tr>
 *   <tr><td>{@value #CORAL_RANDOM}</td><td>{@code true}</td>
 *       <td>legacy coral palette (indices 53/54/55) uses the random-block provider</td></tr>
 *   <tr><td>{@value #CORAL_MODE}</td><td>{@code single}</td>
 *       <td>same three modes as {@value #BASALT_MODE} for the coral palette draws</td></tr>
 *   <tr><td>{@value #CORAL_CHANCE}</td><td>{@code 0.8}</td>
 *       <td>probability that a coral block is replaced (the rest keeps a random vanilla coral
 *       block)</td></tr>
 *   <tr><td>{@value #ZOMBIE_NAUTILUS}</td><td>{@code false}</td>
 *       <td>append {@code minecraft:zombie_nautilus} to the modern spawn pool again (the pre-fix
 *       behaviour was always on)</td></tr>
 *   <tr><td>{@value #ZOMBIE_NAUTILUS_VARIANT}</td><td>{@code false}</td>
 *       <td>apply the {@code nautilus -> zombie_nautilus} {@code entity_replace} group of
 *       {@code mob_variants.json} (the group is marked {@code "enabledBy"} this key)</td></tr>
 *   <tr><td>{@value #WATER_MODERN_ENTITIES}</td><td>{@code false}</td>
 *       <td>append water-only modern mobs ({@code WATER_CREATURE}, {@code AXOLOTLS},
 *       {@code UNDERGROUND_WATER_CREATURE}: nautilus, axolotl, glow squid) to a generated biome's
 *       spawn table. Off because a random dimension has no ocean-biome metadata, so those mobs
 *       would spawn on land/in caves where vanilla never puts them.</td></tr>
 *   <tr><td>{@value #MODERN_TYPES_COUNT_MIN}/{@value #MODERN_TYPES_COUNT_MAX}</td>
 *       <td>{@code 1}/{@code 3}</td>
 *       <td>range of the 26.3-new-mob append per biome (the pre-fix constants)</td></tr>
 *   <tr><td>{@value #ZOMBIE_NAUTILUS_WATER_ONLY}</td><td>{@code true}</td>
 *       <td>M41-B2: make naturally spawned zombie nautilus water-only
 *       ({@code IN_WATER} + {@code OCEAN_FLOOR} + a nautilus-like predicate); {@code false} = the
 *       pre-M41-B2 {@code NO_RESTRICTIONS} behaviour. Does not touch {@value #ZOMBIE_NAUTILUS} or
 *       {@value #ZOMBIE_NAUTILUS_VARIANT}.</td></tr>
 *   <tr><td>{@value #TURTLE_SPAWN_RELAXED}</td><td>{@code true}</td>
 *       <td>M41-B2: in a random infinity dimension a turtle may spawn on any full solid ground with
 *       the vanilla light level, instead of only on sea-level sand</td></tr>
 *   <tr><td>{@value #CAMEL_SPAWN_RELAXED}</td><td>{@code true}</td>
 *       <td>M41-B2: same relaxation for the camel (vanilla requires
 *       {@code #minecraft:camels_spawnable_on})</td></tr>
 * </table>
 */
public final class ContentTuning {

    private ContentTuning() {}

    // ---------------------------------------------------------------------------------------
    // Decor: basalt pillars / coral (RandomPaletteProvider)
    // ---------------------------------------------------------------------------------------

    /** {@code decor.basaltRandom}: rebuild the two vanilla basalt features with random blocks. */
    public static final String BASALT_RANDOM = "decor.basaltRandom";

    /** {@code decor.basaltMode}: {@code single | multi | dyed}. */
    public static final String BASALT_MODE = "decor.basaltMode";

    /** {@code decor.randomChance}: replacement probability of a basalt block (0..1). */
    public static final String RANDOM_CHANCE = "decor.randomChance";

    /** {@code decor.poolSize}: random blocks per palette (1..64). */
    public static final String POOL_SIZE = "decor.poolSize";

    /** {@code decor.dyedChance}: share of the replacements that use a 16-colour family. */
    public static final String DYED_CHANCE = "decor.dyedChance";

    /** {@code decor.coralRandom}: legacy coral palette (53/54/55) uses random blocks. */
    public static final String CORAL_RANDOM = "decor.coralRandom";

    /** {@code decor.coralMode}: {@code single | multi | dyed}. */
    public static final String CORAL_MODE = "decor.coralMode";

    /** {@code decor.coralChance}: replacement probability of a coral block (0..1). */
    public static final String CORAL_CHANCE = "decor.coralChance";

    // ---------------------------------------------------------------------------------------
    // Random mobs: zombie nautilus / water modern mobs
    // ---------------------------------------------------------------------------------------

    /** {@code randomMobs.zombieNautilus}: append zombie_nautilus to the modern spawn pool. */
    public static final String ZOMBIE_NAUTILUS = "randomMobs.zombieNautilus";

    /** {@code randomMobs.zombieNautilusVariant}: apply nautilus -> zombie_nautilus. */
    public static final String ZOMBIE_NAUTILUS_VARIANT = "randomMobs.zombieNautilusVariant";

    /** {@code randomMobs.waterModernEntities}: append water-only modern mobs. */
    public static final String WATER_MODERN_ENTITIES = "randomMobs.waterModernEntities";

    /** {@code randomMobs.modernTypesCount.min}: lower bound of the per-biome modern mob append. */
    public static final String MODERN_TYPES_COUNT_MIN = "randomMobs.modernTypesCount.min";

    /** {@code randomMobs.modernTypesCount.max}: upper bound of the per-biome modern mob append. */
    public static final String MODERN_TYPES_COUNT_MAX = "randomMobs.modernTypesCount.max";

    /** {@code randomMobs.zombieNautilusWaterOnly}: M41-B2 water-only zombie nautilus. */
    public static final String ZOMBIE_NAUTILUS_WATER_ONLY = "randomMobs.zombieNautilusWaterOnly";

    /** {@code randomMobs.turtleSpawnRelaxed}: M41-B2 turtle spawn relaxation in random dimensions. */
    public static final String TURTLE_SPAWN_RELAXED = "randomMobs.turtleSpawnRelaxed";

    /** {@code randomMobs.camelSpawnRelaxed}: M41-B2 camel spawn relaxation in random dimensions. */
    public static final String CAMEL_SPAWN_RELAXED = "randomMobs.camelSpawnRelaxed";

    /** Pre-M39 lower bound, kept as the documented default of the count range. */
    public static final int DEFAULT_MODERN_TYPES_MIN = 1;

    /** Pre-M39 upper bound, kept as the documented default of the count range. */
    public static final int DEFAULT_MODERN_TYPES_MAX = 3;

    /** Replacement probability default: high on purpose ("the player must clearly see it"). */
    public static final double DEFAULT_RANDOM_CHANCE = 0.8;

    /** Coral replacement probability default (same reasoning as the basalt chance). */
    public static final double DEFAULT_CORAL_CHANCE = 0.8;

    /** Share of replacements that use a 16-colour family. */
    public static final double DEFAULT_DYED_CHANCE = 0.25;

    /** Random blocks per palette. */
    public static final int DEFAULT_POOL_SIZE = 8;

    /** The three replacement modes (the config strings in {@link #BASALT_MODE}). */
    public enum DecorMode {
        /** One random block for the whole feature ("整体单色"). */
        SINGLE("single"),
        /** Every placed block is an independent draw (20w14 "mixed" look). */
        MULTI("multi"),
        /** One 16-colour family per palette, colour per block. */
        DYED("dyed");

        private final String id;

        DecorMode(String id) {
            this.id = id;
        }

        /** The config spelling. */
        public String id() {
            return this.id;
        }

        /** Parses the config spelling; anything unknown falls back to {@link #SINGLE}. */
        public static DecorMode parse(String raw) {
            if (raw != null) {
                String flat = raw.strip().toLowerCase(java.util.Locale.ROOT);
                for (DecorMode mode : values()) {
                    if (mode.id.equals(flat)) {
                        return mode;
                    }
                }
            }
            return SINGLE;
        }
    }

    static {
        TuningSupport.define(BASALT_RANDOM, "true",
                "rebuild minecraft:basalt_pillar/large_basalt_columns with a random-block provider"
                        + " (the random dimensions used to grow vanilla basalt)");
        TuningSupport.define(BASALT_MODE, "single",
                "basalt replacement mode: single (one block per feature) | multi (per block) |"
                        + " dyed (one 16-colour family, colour per block)");
        TuningSupport.define(RANDOM_CHANCE, "0.8",
                "probability 0..1 that a basalt block is replaced; the rest stays vanilla basalt");
        TuningSupport.define(POOL_SIZE, "8",
                "how many random blocks a basalt/coral palette picks from the safe block pool");
        TuningSupport.define(DYED_CHANCE, "0.25",
                "in single/multi mode: share of the replacements that use a 16-colour ColoredBlocks"
                        + " family (concrete powder, wool, terracotta, ...)");
        TuningSupport.define(CORAL_RANDOM, "true",
                "make the 20w14 coral palette (indices 53/54/55) place random blocks instead of a"
                        + " random vanilla coral block");
        TuningSupport.define(CORAL_MODE, "single",
                "coral replacement mode: single | multi | dyed (same meaning as decor.basaltMode)");
        TuningSupport.define(CORAL_CHANCE, "0.8",
                "probability 0..1 that a coral block is replaced; the rest stays a random vanilla"
                        + " coral block");
        TuningSupport.define(ZOMBIE_NAUTILUS, "false",
                "append minecraft:zombie_nautilus to the generated biomes' modern spawn pool"
                        + " (false = the user-reported 'zombie nautilus everywhere' fix)");
        TuningSupport.define(ZOMBIE_NAUTILUS_VARIANT, "false",
                "apply the nautilus -> zombie_nautilus entity_replace group of mob_variants.json");
        TuningSupport.define(WATER_MODERN_ENTITIES, "false",
                "append water-only modern mobs (nautilus/axolotl/glow squid) to a generated biome;"
                        + " off because a random dimension cannot say whether a biome 'is water'");
        TuningSupport.define(MODERN_TYPES_COUNT_MIN, "1",
                "minimum number of 26.3-new mobs appended per generated biome");
        TuningSupport.define(MODERN_TYPES_COUNT_MAX, "3",
                "maximum number of 26.3-new mobs appended per generated biome");
        TuningSupport.define(ZOMBIE_NAUTILUS_WATER_ONLY, "true",
                "M41-B2: naturally spawned zombie nautilus may only appear in water (IN_WATER +"
                        + " OCEAN_FLOOR + nautilus-like predicate); false = the pre-fix NO_RESTRICTIONS"
                        + " behaviour (it spawned on land/air and fell to death)");
        TuningSupport.define(TURTLE_SPAWN_RELAXED, "true",
                "M41-B2: in an infinity:dim_<id> random dimension a turtle may spawn on any full solid"
                        + " ground with the vanilla light level instead of only on sea-level sand");
        TuningSupport.define(CAMEL_SPAWN_RELAXED, "true",
                "M41-B2: in an infinity:dim_<id> random dimension a camel may spawn on any full solid"
                        + " ground with the vanilla light level instead of only on camels_spawnable_on");
    }

    // ---------------------------------------------------------------------------------------
    // Decor getters
    // ---------------------------------------------------------------------------------------

    /** Whether the two basalt features are rebuilt with random blocks. */
    public static boolean basaltRandom() {
        return TuningSupport.flag(BASALT_RANDOM, true);
    }

    /** The basalt replacement mode. */
    public static DecorMode basaltMode() {
        return DecorMode.parse(TuningSupport.text(BASALT_MODE, DecorMode.SINGLE.id()));
    }

    /** Probability (0..1) that a basalt block is replaced. */
    public static double basaltChance() {
        return TuningSupport.decimal(RANDOM_CHANCE, DEFAULT_RANDOM_CHANCE, 0.0, 1.0);
    }

    /** Number of random blocks a palette picks. */
    public static int poolSize() {
        return TuningSupport.integer(POOL_SIZE, DEFAULT_POOL_SIZE, 1, 64);
    }

    /** Share of the replacements that use a 16-colour family. */
    public static double dyedChance() {
        return TuningSupport.decimal(DYED_CHANCE, DEFAULT_DYED_CHANCE, 0.0, 1.0);
    }

    /** Whether the coral palette indices 53/54/55 place random blocks. */
    public static boolean coralRandom() {
        return TuningSupport.flag(CORAL_RANDOM, true);
    }

    /** The coral replacement mode. */
    public static DecorMode coralMode() {
        return DecorMode.parse(TuningSupport.text(CORAL_MODE, DecorMode.SINGLE.id()));
    }

    /** Probability (0..1) that a coral block is replaced. */
    public static double coralChance() {
        return TuningSupport.decimal(CORAL_CHANCE, DEFAULT_CORAL_CHANCE, 0.0, 1.0);
    }

    // ---------------------------------------------------------------------------------------
    // Random-mob getters
    // ---------------------------------------------------------------------------------------

    /** Whether zombie_nautilus may be appended to a generated biome's spawn table again. */
    public static boolean zombieNautilus() {
        return TuningSupport.flag(ZOMBIE_NAUTILUS, false);
    }

    /** Whether the {@code nautilus -> zombie_nautilus} variant group is applied. */
    public static boolean zombieNautilusVariant() {
        return TuningSupport.flag(ZOMBIE_NAUTILUS_VARIANT, false);
    }

    /** Whether water-only modern mobs are appended to a generated biome's spawn table. */
    public static boolean waterModernEntities() {
        return TuningSupport.flag(WATER_MODERN_ENTITIES, false);
    }

    /**
     * The number of 26.3-new mobs appended per generated biome, repaired to
     * {@code min <= max} and clamped to {@code 0..16}.
     *
     * @return {@code [min, max]}
     */
    public static int[] modernTypesCount() {
        return TuningSupport.integerRange(MODERN_TYPES_COUNT_MIN, DEFAULT_MODERN_TYPES_MIN,
                MODERN_TYPES_COUNT_MAX, DEFAULT_MODERN_TYPES_MAX, 0, 16);
    }

    /** The lower bound of {@link #modernTypesCount()} alone. */
    public static int modernTypesCountMin() {
        return modernTypesCount()[0];
    }

    /** The upper bound of {@link #modernTypesCount()} alone. */
    public static int modernTypesCountMax() {
        return modernTypesCount()[1];
    }

    // ---------------------------------------------------------------------------------------
    // M41-B2 spawn-fix getters
    // ---------------------------------------------------------------------------------------

    /**
     * Whether naturally spawned zombie nautilus is restricted to water. Default {@code true}; see
     * {@link SpawnFixRules} for the placement/predicate this controls.
     */
    public static boolean zombieNautilusWaterOnly() {
        return TuningSupport.flag(ZOMBIE_NAUTILUS_WATER_ONLY, true);
    }

    /** Whether turtles may spawn on any full solid ground in a random dimension. Default {@code true}. */
    public static boolean turtleSpawnRelaxed() {
        return TuningSupport.flag(TURTLE_SPAWN_RELAXED, true);
    }

    /** Whether camels may spawn on any full solid ground in a random dimension. Default {@code true}. */
    public static boolean camelSpawnRelaxed() {
        return TuningSupport.flag(CAMEL_SPAWN_RELAXED, true);
    }
}
